package moe.antimony.hoshi.epub

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubMetadataRecoveryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun metadataCopyEscapesOnlyOnceAndNeverTouchesBodyOrStyle() {
        val root = folder.newFolder("source")
        val scratch = folder.newFolder("scratch")
        writeMinimalExtractedEpub(root, title = "A & B &amp; C", firstChapterHtml = "A & B")
        val opf = root.resolve("OPS/package.opf")
        opf.writeText(opf.readText().replace("</manifest>", """
            <item id="toc" href="text/nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
            </manifest>"""))
        val nav = root.resolve("OPS/text/nav.xhtml")
        nav.writeText("""<html><body><nav>R&D &amp; A &nbsp; B &#169; <![CDATA[x & y]]></nav></body></html>""")
        val before = root.walk().filter(File::isFile).associateWith { it.readBytes() }
        stageEpubMetadata(root, scratch)
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val title = xml.parse(scratch.resolve("OPS/package.opf")).getElementsByTagName("dc:title").item(0)
        assertEquals("A & B & C", title.textContent)
        val body = xml.parse(scratch.resolve("OPS/text/nav.xhtml")).documentElement.textContent
        assertEquals("R&D & A \u00a0 B © x & y", body)
        assertEquals(3, scratch.walk().count(File::isFile))
        before.forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
    }

    @Test fun recoveryCannotCopyResourcesOutsideTheExtraction() {
        val root = folder.newFolder("source")
        val scratch = folder.newFolder("scratch")
        writeMinimalExtractedEpub(root)
        val container = root.resolve("META-INF/container.xml")
        container.writeText(container.readText().replace("OPS/package.opf", "%2e%2e/outside.opf"))
        assertThrows(IllegalArgumentException::class.java) { stageEpubMetadata(root, scratch) }
        assertFalse(folder.root.resolve("outside.opf").exists())
    }
}
