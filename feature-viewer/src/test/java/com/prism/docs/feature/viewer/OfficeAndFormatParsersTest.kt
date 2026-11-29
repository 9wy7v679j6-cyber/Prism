package com.prism.docs.feature.viewer

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.prism.docs.feature.viewer.formats.DocxBlock
import com.prism.docs.feature.viewer.formats.DocxParser
import com.prism.docs.feature.viewer.formats.EpubBlock
import com.prism.docs.feature.viewer.formats.EpubParser
import com.prism.docs.feature.viewer.formats.PptxElement
import com.prism.docs.feature.viewer.formats.PptxParser
import com.prism.docs.feature.viewer.formats.PptxShapeKind
import com.prism.docs.feature.viewer.formats.SafeZipReader
import com.prism.docs.feature.viewer.formats.XlsxParser
import com.prism.docs.feature.viewer.formats.ZipArchiveParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfficeAndFormatParsersTest {

  private fun samplePngBytes(): ByteArray {
    val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(android.graphics.Color.BLUE)
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
    return out.toByteArray()
  }

  private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
    val bos = ByteArrayOutputStream()
    ZipOutputStream(bos).use { zos ->
      entries.forEach { (name, data) ->
        zos.putNextEntry(ZipEntry(name))
        zos.write(data)
        zos.closeEntry()
      }
    }
    return bos.toByteArray()
  }

  @Test
  fun docxParserRendersHeadingsStylesListsTablesImagesHyperlinksAndSearch() {
    val documentXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                  xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                  xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                  xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
        <w:body>
          <w:p>
            <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
            <w:r><w:t>Pharmacology Summary</w:t></w:r>
          </w:p>
          <w:p>
            <w:r><w:rPr><w:b/><w:i/><w:u w:val="single"/></w:rPr><w:t>Beta receptors</w:t></w:r>
            <w:r><w:t> regulate cardiac output. Visit </w:t></w:r>
            <w:hyperlink r:id="rIdSafe"><w:r><w:t>Reference Guide</w:t></w:r></w:hyperlink>
            <w:hyperlink r:id="rIdEvil"><w:r><w:t>Blocked Link</w:t></w:r></w:hyperlink>
          </w:p>
          <w:p>
            <w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr>
            <w:r><w:t>Propranolol blocks beta receptors</w:t></w:r>
          </w:p>
          <w:tbl>
            <w:tr>
              <w:tc><w:p><w:r><w:t>Drug</w:t></w:r></w:p></w:tc>
              <w:tc><w:p><w:r><w:t>Target</w:t></w:r></w:p></w:tc>
            </w:tr>
            <w:tr>
              <w:tc><w:p><w:r><w:t>Atenolol</w:t></w:r></w:p></w:tc>
              <w:tc><w:p><w:r><w:t>Beta-1 receptors</w:t></w:r></w:p></w:tc>
            </w:tr>
          </w:tbl>
          <w:p>
            <w:r><w:drawing><a:blip r:embed="rIdImg1"/></w:drawing></w:r>
          </w:p>
          <w:p><m:oMath><m:r><m:t>x^2</m:t></m:r></m:oMath></w:p>
        </w:body>
      </w:document>
    """.trimIndent().toByteArray()

    val relsXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rIdSafe" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="https://example.org/pharma"/>
        <Relationship Id="rIdEvil" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="javascript:alert(1)"/>
        <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/diagram.png"/>
      </Relationships>
    """.trimIndent().toByteArray()

    val docxBytes =
      buildZipBytes(
        mapOf(
          "word/document.xml" to documentXml,
          "word/_rels/document.xml.rels" to relsXml,
          "word/media/diagram.png" to samplePngBytes(),
        )
      )

    val startNs = System.nanoTime()
    val parsed = DocxParser.parse(docxBytes.inputStream()).getOrThrow()
    val parseMs = (System.nanoTime() - startNs) / 1_000_000.0

    assertTrue("Expected unsupported banner flag for equation", parsed.hasUnsupportedContent)
    assertTrue(parsed.blocks.any { it is DocxBlock.Heading && it.level == 1 && it.plainText == "Pharmacology Summary" })

    val para = parsed.blocks.filterIsInstance<DocxBlock.Paragraph>().first()
    val styledRun = para.runs.first()
    assertTrue(styledRun.bold && styledRun.italic && styledRun.underline)
    assertTrue(para.runs.any { it.hyperlinkUrl == "https://example.org/pharma" })
    assertFalse("javascript: scheme must be stripped", para.runs.any { it.hyperlinkUrl?.startsWith("javascript:") == true })

    assertTrue(parsed.blocks.any { it is DocxBlock.ListItem && it.plainText.contains("Propranolol") })
    val table = parsed.blocks.filterIsInstance<DocxBlock.Table>().first()
    assertEquals(2, table.rows.size)
    assertEquals("Atenolol", table.rows[1][0])
    assertTrue(parsed.blocks.any { it is DocxBlock.ImageBlock })

    val searchStartNs = System.nanoTime()
    val hits = DocxParser.search(parsed, "RECEPTORS")
    val searchMs = (System.nanoTime() - searchStartNs) / 1_000_000.0
    assertEquals(3, hits.size)
    println("MEASURE_DOCX: parseMs=$parseMs searchMs=$searchMs blocks=${parsed.blocks.size} hits=${hits.size}")
  }

  @Test
  fun xlsxParserReadsMultipleSheetsComputedValuesFormatsAndSearch() {
    val workbookXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
        <sheets>
          <sheet name="Q1 Revenue" sheetId="1" r:id="rId1"/>
          <sheet name="Targets" sheetId="2" r:id="rId2"/>
        </sheets>
      </workbook>
    """.trimIndent().toByteArray()

    val wbRelsXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
        <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
      </Relationships>
    """.trimIndent().toByteArray()

    val sharedStringsXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="4" uniqueCount="4">
        <si><t>Region</t></si>
        <si><t>Amount</t></si>
        <si><t>North</t></si>
        <si><t>Total</t></si>
      </sst>
    """.trimIndent().toByteArray()

    val stylesXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <numFmts count="1">
          <numFmt numFmtId="164" formatCode="${'$'}#,##0.00"/>
        </numFmts>
        <cellXfs count="4">
          <xf numFmtId="0"/>
          <xf numFmtId="164"/>
          <xf numFmtId="9"/>
          <xf numFmtId="14"/>
        </cellXfs>
      </styleSheet>
    """.trimIndent().toByteArray()

    val sheet1Xml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <sheetData>
          <row r="1">
            <c r="A1" t="s"><v>0</v></c>
            <c r="B1" t="s"><v>1</v></c>
            <c r="C1" t="inlineStr"><is><t>Growth</t></is></c>
            <c r="D1" t="inlineStr"><is><t>Launch Date</t></is></c>
          </row>
          <row r="2">
            <c r="A2" t="s"><v>2</v></c>
            <c r="B2" s="1"><v>1250.5</v></c>
            <c r="C2" s="2"><v>0.25</v></c>
            <c r="D2" s="3"><v>45658</v></c>
          </row>
          <row r="3">
            <c r="A3" t="s"><v>3</v></c>
            <c r="B3" s="1"><f>SUM(B2:B2)</f><v>1250.5</v></c>
          </row>
        </sheetData>
      </worksheet>
    """.trimIndent().toByteArray()

    val sheet2Xml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <sheetData>
          <row r="1">
            <c r="A1" t="inlineStr"><is><t>North Target</t></is></c>
          </row>
        </sheetData>
      </worksheet>
    """.trimIndent().toByteArray()

    val xlsxBytes =
      buildZipBytes(
        mapOf(
          "xl/workbook.xml" to workbookXml,
          "xl/_rels/workbook.xml.rels" to wbRelsXml,
          "xl/sharedStrings.xml" to sharedStringsXml,
          "xl/styles.xml" to stylesXml,
          "xl/worksheets/sheet1.xml" to sheet1Xml,
          "xl/worksheets/sheet2.xml" to sheet2Xml,
          "xl/charts/chart1.xml" to "<chart/>".toByteArray(),
        )
      )

    val startNs = System.nanoTime()
    val workbook = XlsxParser.parse(xlsxBytes.inputStream()).getOrThrow()
    val parseMs = (System.nanoTime() - startNs) / 1_000_000.0

    assertTrue("Chart should trigger unsupported banner", workbook.hasUnsupportedContent)
    assertEquals(2, workbook.sheets.size)
    assertEquals("Q1 Revenue", workbook.sheets[0].name)
    val row2 = workbook.sheets[0].rows[1]
    assertEquals("North", row2[0].displayValue)
    assertEquals("$1,250.50", row2[1].displayValue)
    assertEquals("25%", row2[2].displayValue)
    assertEquals("2025-01-01", row2[3].displayValue)

    val formulaCell = workbook.sheets[0].rows[2][1]
    assertEquals("$1,250.50", formulaCell.displayValue)
    assertEquals("SUM(B2:B2)", formulaCell.formula)

    val hits = XlsxParser.search(workbook, "north")
    assertEquals(2, hits.size)
    assertEquals(0, hits[0].primaryIndex)
    assertEquals(1, hits[1].primaryIndex)
    println("MEASURE_XLSX: parseMs=$parseMs sheets=${workbook.sheets.size} hits=${hits.size}")
  }

  @Test
  fun pptxParserExtractsSlidesShapesImagesSpeakerNotesAndSearch() {
    val presentationXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
        <p:sldIdLst>
          <p:sldId id="256" r:id="rId1"/>
          <p:sldId id="257" r:id="rId2"/>
        </p:sldIdLst>
        <p:sldSz cx="12192000" cy="6858000"/>
      </p:presentation>
    """.trimIndent().toByteArray()

    val presRels = """
      <?xml version="1.0" encoding="UTF-8"?>
      <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/>
        <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide2.xml"/>
      </Relationships>
    """.trimIndent().toByteArray()

    val slide1Xml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
             xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
             xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
        <p:cSld>
          <p:spTree>
            <p:sp>
              <p:spPr>
                <a:xfrm><a:off x="609600" y="685800"/><a:ext cx="10000000" cy="1400000"/></a:xfrm>
                <a:prstGeom prst="rect"/>
              </p:spPr>
              <p:txBody>
                <a:p><a:r><a:rPr b="1" sz="3200"/><a:t>Quarterly Roadmap</a:t></a:r></a:p>
              </p:txBody>
            </p:sp>
            <p:sp>
              <p:spPr>
                <a:xfrm><a:off x="609600" y="2400000"/><a:ext cx="3600000" cy="2400000"/></a:xfrm>
                <a:prstGeom prst="ellipse"/>
                <a:solidFill><a:srgbClr val="3B82F6"/></a:solidFill>
              </p:spPr>
              <p:txBody>
                <a:p><a:r><a:t>Offline First</a:t></a:r></a:p>
              </p:txBody>
            </p:sp>
            <p:pic>
              <p:blipFill><a:blip r:embed="rIdImg"/></p:blipFill>
              <p:spPr><a:xfrm><a:off x="5000000" y="2400000"/><a:ext cx="3000000" cy="2000000"/></a:xfrm></p:spPr>
            </p:pic>
          </p:spTree>
        </p:cSld>
      </p:sld>
    """.trimIndent().toByteArray()

    val slide1Rels = """
      <?xml version="1.0" encoding="UTF-8"?>
      <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rIdImg" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/chart.png"/>
        <Relationship Id="rIdNotes" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide1.xml"/>
      </Relationships>
    """.trimIndent().toByteArray()

    val notes1Xml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
               xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
        <p:cSld>
          <p:spTree>
            <p:sp>
              <p:txBody><a:p><a:r><a:t>Emphasize zero-cloud offline speed during demo.</a:t></a:r></a:p></p:txBody>
            </p:sp>
          </p:spTree>
        </p:cSld>
      </p:notes>
    """.trimIndent().toByteArray()

    val slide2Xml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
             xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
        <p:cSld>
          <p:spTree>
            <p:sp>
              <p:spPr><a:xfrm><a:off x="609600" y="685800"/><a:ext cx="10000000" cy="1400000"/></a:xfrm></p:spPr>
              <p:txBody><a:p><a:r><a:t>Roadmap Milestones</a:t></a:r></a:p></p:txBody>
            </p:sp>
          </p:spTree>
        </p:cSld>
      </p:sld>
    """.trimIndent().toByteArray()

    val pptxBytes =
      buildZipBytes(
        mapOf(
          "ppt/presentation.xml" to presentationXml,
          "ppt/_rels/presentation.xml.rels" to presRels,
          "ppt/slides/slide1.xml" to slide1Xml,
          "ppt/slides/_rels/slide1.xml.rels" to slide1Rels,
          "ppt/slides/slide2.xml" to slide2Xml,
          "ppt/notesSlides/notesSlide1.xml" to notes1Xml,
          "ppt/media/chart.png" to samplePngBytes(),
        )
      )

    val startNs = System.nanoTime()
    val deck = PptxParser.parse(pptxBytes.inputStream()).getOrThrow()
    val parseMs = (System.nanoTime() - startNs) / 1_000_000.0

    assertEquals(2, deck.slides.size)
    assertEquals(16f / 9f, deck.aspectRatio, 0.02f)
    val slide1 = deck.slides[0]
    assertTrue(slide1.elements.any { it is PptxElement.TextBox && it.plainText.contains("Quarterly Roadmap") })
    assertTrue(slide1.elements.any { it is PptxElement.BasicShape && it.kind == PptxShapeKind.ELLIPSE })
    assertTrue(slide1.elements.any { it is PptxElement.ImageBox })
    assertTrue(slide1.speakerNotes.contains("zero-cloud offline speed"))

    val hits = PptxParser.search(deck, "roadmap")
    assertEquals(2, hits.size)
    assertEquals(0, hits[0].primaryIndex)
    assertEquals(1, hits[1].primaryIndex)
    println("MEASURE_PPTX: parseMs=$parseMs slides=${deck.slides.size} hits=${hits.size}")
  }

  @Test
  fun epubAndZipParsersHandleChaptersSearchAndBlockZipSlipTraversal() {
    val containerXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
        <rootfiles>
          <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
        </rootfiles>
      </container>
    """.trimIndent().toByteArray()

    val opfXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
        <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
          <dc:title>Prism Field Guide</dc:title>
          <dc:creator>Prism Press</dc:creator>
        </metadata>
        <manifest>
          <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
          <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
          <item id="fig1" href="images/fig1.png" media-type="image/png"/>
        </manifest>
        <spine>
          <itemref idref="ch1"/>
          <itemref idref="ch2"/>
        </spine>
      </package>
    """.trimIndent().toByteArray()

    val ch1Xhtml = """
      <html xmlns="http://www.w3.org/1999/xhtml">
        <head><title>Chapter One</title></head>
        <body>
          <h1>Introduction</h1>
          <p>Prism renders <b>offline</b> documents with <i>reflowable</i> layouts.</p>
          <img src="images/fig1.png" alt="Figure 1"/>
        </body>
      </html>
    """.trimIndent().toByteArray()

    val ch2Xhtml = """
      <html xmlns="http://www.w3.org/1999/xhtml">
        <head><title>Chapter Two</title></head>
        <body>
          <h2>Offline Notes</h2>
          <ul><li>Fast search across chapters</li></ul>
        </body>
      </html>
    """.trimIndent().toByteArray()

    val epubBytes =
      buildZipBytes(
        mapOf(
          "META-INF/container.xml" to containerXml,
          "OEBPS/content.opf" to opfXml,
          "OEBPS/ch1.xhtml" to ch1Xhtml,
          "OEBPS/ch2.xhtml" to ch2Xhtml,
          "OEBPS/images/fig1.png" to samplePngBytes(),
        )
      )

    val epubStart = System.nanoTime()
    val book = EpubParser.parse(epubBytes.inputStream()).getOrThrow()
    val epubMs = (System.nanoTime() - epubStart) / 1_000_000.0

    assertEquals("Prism Field Guide", book.title)
    assertEquals(2, book.chapters.size)
    assertTrue(book.chapters[0].blocks.any { it is EpubBlock.ImageBlock })
    val epubHits = EpubParser.search(book, "offline")
    assertEquals(2, epubHits.size)
    println("MEASURE_EPUB: parseMs=$epubMs chapters=${book.chapters.size} hits=${epubHits.size}")

    // ZIP parser & Zip Slip traversal defense
    assertNull(SafeZipReader.normalizeEntryPath("../etc/passwd"))
    assertNull(SafeZipReader.normalizeEntryPath("docs/../../evil.txt"))
    assertEquals("docs/readme.txt", SafeZipReader.normalizeEntryPath("/docs/./readme.txt"))

    val context = ApplicationProvider.getApplicationContext<Application>()
    val zipFile = File(context.cacheDir, "test_bundle.zip").apply {
      writeBytes(
        buildZipBytes(
          mapOf(
            "docs/readme.txt" to "Hello from inside ZIP!".toByteArray(),
            "../evil_escape.txt" to "blocked".toByteArray(),
          )
        )
      )
    }
    try {
      val parsedZip = ZipArchiveParser.parse(zipFile.inputStream()).getOrThrow()
      assertEquals(1, parsedZip.totalFiles)
      assertTrue(parsedZip.hasUnsupportedContent)
      assertEquals("docs/readme.txt", parsedZip.entries.first().normalizedPath)

      val extracted =
        SafeZipReader.extractSingleEntryToCache(
          context = context,
          uriString = zipFile.toURI().toString(),
          targetNormalizedPath = "docs/readme.txt",
        ).getOrThrow()
      assertEquals("Hello from inside ZIP!", extracted.readText())
      extracted.delete()

      val blocked =
        SafeZipReader.extractSingleEntryToCache(
          context = context,
          uriString = zipFile.toURI().toString(),
          targetNormalizedPath = "../evil_escape.txt",
        )
      assertTrue("Zip Slip extraction must fail", blocked.isFailure)
    } finally {
      zipFile.delete()
    }
  }
}
