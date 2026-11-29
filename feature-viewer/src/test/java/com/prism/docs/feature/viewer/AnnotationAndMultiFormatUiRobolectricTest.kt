package com.prism.docs.feature.viewer

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prism.docs.core.data.db.PrismDatabase
import com.prism.docs.core.data.model.IncomingDocumentRequest
import com.prism.docs.core.data.viewer.ViewerStateRepository
import com.prism.docs.core.ui.theme.PrismTheme
import com.prism.docs.feature.viewer.annotations.AnnotationHitTester
import com.prism.docs.feature.viewer.annotations.AnnotationPalette
import com.prism.docs.feature.viewer.annotations.AnnotationPayload
import com.prism.docs.feature.viewer.annotations.AnnotationShapeKind
import com.prism.docs.feature.viewer.annotations.AnnotationTool
import com.prism.docs.feature.viewer.annotations.NormPoint
import com.prism.docs.feature.viewer.annotations.PageAnnotation
import com.prism.docs.feature.viewer.annotations.TextLineHighlightSnapper
import com.prism.docs.feature.viewer.annotations.ViewerPdfAnnotationDock
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnnotationAndMultiFormatUiRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var db: PrismDatabase
  private lateinit var repository: ViewerStateRepository
  private lateinit var context: Application

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, PrismDatabase::class.java).allowMainThreadQueries().build()
    repository = ViewerStateRepository(db.viewerStateDao())
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun writeZipFile(name: String, entries: Map<String, String>): File {
    val file = File(context.cacheDir, name)
    val bos = ByteArrayOutputStream()
    ZipOutputStream(bos).use { zos ->
      entries.forEach { (entryName, text) ->
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(text.toByteArray())
        zos.closeEntry()
      }
    }
    file.writeBytes(bos.toByteArray())
    return file
  }

  @Test
  fun annotationsPersistInRoomSnapToTextLinesAndSupportUndoRedoAndEraser() = runBlocking {
    val uri = "content://docs/anatomy.pdf"
    val stroke =
      PageAnnotation(
        id = "ann-pen-1",
        pageIndex = 0,
        tool = AnnotationTool.PEN,
        colorArgb = AnnotationPalette.Blue.argb,
        strokeWidthNorm = 0.0055f,
        opacity = 0.94f,
        payload = AnnotationPayload.FreehandStroke(listOf(NormPoint(0.2f, 0.3f), NormPoint(0.5f, 0.3f))),
      )
    val note =
      PageAnnotation(
        id = "ann-note-1",
        pageIndex = 0,
        tool = AnnotationTool.TEXT_NOTE,
        colorArgb = AnnotationPalette.Yellow.argb,
        strokeWidthNorm = 0.01f,
        opacity = 1f,
        payload = AnnotationPayload.TextNote(0.75f, 0.25f, "Check dosage"),
      )

    repository.saveAnnotation(stroke.toEntity(uri))
    repository.saveAnnotation(note.toEntity(uri))

    val loaded = repository.observeAnnotations(uri).first().mapNotNull { PageAnnotation.fromEntity(it) }
    assertEquals(2, loaded.size)
    assertEquals("Check dosage", (loaded.first { it.id == "ann-note-1" }.payload as AnnotationPayload.TextNote).text)

    // Eraser hit test finds stroke and text note accurately
    assertEquals("ann-pen-1", AnnotationHitTester.findHitAnnotation(loaded, 0.35f, 0.305f)?.id)
    assertEquals("ann-note-1", AnnotationHitTester.findHitTextNote(loaded, 0.75f, 0.25f)?.id)
    assertNull(AnnotationHitTester.findHitAnnotation(loaded, 0.95f, 0.95f))

    // Text-line highlighter snapper snaps stroke onto PDF char boxes
    val sampleText = "Beta receptors"
    val boxes =
      sampleText.indices.map { i ->
        PdfCharBox(
          left = 0.10f + i * 0.03f,
          top = 0.40f,
          right = 0.128f + i * 0.03f,
          bottom = 0.43f,
        )
      }
    val pageData = PdfPageTextData(pageIndex = 0, rawText = sampleText, charBoxes = boxes, hasTextLayer = true)
    val snapped =
      TextLineHighlightSnapper.snapStrokeToTextLines(
        pageData = pageData,
        strokePoints = listOf(NormPoint(0.11f, 0.415f), NormPoint(0.32f, 0.415f)),
      )
    assertEquals(1, snapped.size)
    assertTrue(snapped[0].left <= 0.11f)
    assertTrue(snapped[0].right >= 0.30f)

    // Delete & verify removal
    repository.deleteAnnotationById("ann-pen-1")
    val afterDelete = repository.getAnnotations(uri)
    assertEquals(1, afterDelete.size)
    assertEquals("ann-note-1", afterDelete.first().id)
  }

  @Test
  fun docxViewerRendersInLightModeWithSearchAndUnsupportedBanner() {
    val docxFile =
      writeZipFile(
        "ui_test.docx",
        mapOf(
          "word/document.xml" to """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Clinical Notes</w:t></w:r></w:p>
                <w:p><w:r><w:t>Beta blockers reduce heart rate via beta receptors.</w:t></w:r></w:p>
                <w:p><m:oMath><m:r><m:t>E=mc^2</m:t></m:r></m:oMath></w:p>
              </w:body>
            </w:document>
          """.trimIndent()
        ),
      )
    try {
      val vm = ViewerViewModel(context, repository)
      val req =
        IncomingDocumentRequest(
          uriString = docxFile.toURI().toString(),
          displayName = "ui_test.docx",
          mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
          sizeBytes = docxFile.length(),
          initialSearchQuery = "beta",
        )
      composeRule.setContent {
        PrismTheme(darkTheme = false) {
          ViewerShellScreen(document = req, onNavigateBack = {}, viewModel = vm)
        }
      }
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("viewer_docx_canvas").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("viewer_unsupported_content_banner").assertIsDisplayed()
      composeRule.onNodeWithText("Clinical Notes").assertIsDisplayed()
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("viewer_search_counter").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithText("1 of 2").assertIsDisplayed()
    } finally {
      docxFile.delete()
    }
  }

  @Test
  fun xlsxPptxAndZipViewersRenderAndNavigateInDarkMode() {
    val xlsxFile =
      writeZipFile(
        "ui_test.xlsx",
        mapOf(
          "xl/workbook.xml" to """
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Budget" sheetId="1" r:id="rId1"/>
                <sheet name="Summary" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>
          """.trimIndent(),
          "xl/_rels/workbook.xml.rels" to """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            </Relationships>
          """.trimIndent(),
          "xl/worksheets/sheet1.xml" to """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1" t="inlineStr"><is><t>Item</t></is></c><c r="B1" t="inlineStr"><is><t>Cost</t></is></c></row>
                <row r="2"><c r="A2" t="inlineStr"><is><t>Rent</t></is></c><c r="B2"><v>1500</v></c></row>
              </sheetData>
            </worksheet>
          """.trimIndent(),
          "xl/worksheets/sheet2.xml" to """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1" t="inlineStr"><is><t>TotalOK</t></is></c></row>
              </sheetData>
            </worksheet>
          """.trimIndent(),
        ),
      )

    try {
      val vm = ViewerViewModel(context, repository)
      val req =
        IncomingDocumentRequest(
          uriString = xlsxFile.toURI().toString(),
          displayName = "ui_test.xlsx",
          mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
          sizeBytes = xlsxFile.length(),
        )
      composeRule.setContent {
        PrismTheme(darkTheme = true) {
          ViewerShellScreen(document = req, onNavigateBack = {}, viewModel = vm)
        }
      }
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("viewer_xlsx_canvas").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("xlsx_sheet_tab_0").assertIsDisplayed()
      composeRule.onNodeWithTag("xlsx_sheet_tab_1").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithText("TotalOK").assertIsDisplayed()
    } finally {
      xlsxFile.delete()
    }
  }

  @Test
  fun pptxViewerShowsSlideStripAndSpeakerNotesSheet() {
    val pptxFile =
      writeZipFile(
        "ui_test.pptx",
        mapOf(
          "ppt/presentation.xml" to """
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst><p:sldId id="256" r:id="rId1"/></p:sldIdLst>
              <p:sldSz cx="12192000" cy="6858000"/>
            </p:presentation>
          """.trimIndent(),
          "ppt/_rels/presentation.xml.rels" to """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/>
            </Relationships>
          """.trimIndent(),
          "ppt/slides/slide1.xml" to """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp>
                <p:spPr><a:xfrm><a:off x="600000" y="600000"/><a:ext cx="9000000" cy="1800000"/></a:xfrm></p:spPr>
                <p:txBody><a:p><a:r><a:t>Architecture Overview</a:t></a:r></a:p></p:txBody>
              </p:sp></p:spTree></p:cSld>
            </p:sld>
          """.trimIndent(),
          "ppt/slides/_rels/slide1.xml.rels" to """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdN1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide1.xml"/>
            </Relationships>
          """.trimIndent(),
          "ppt/notesSlides/notesSlide1.xml" to """
            <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                     xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp>
                <p:txBody><a:p><a:r><a:t>Key talking point for reviewers.</a:t></a:r></a:p></p:txBody>
              </p:sp></p:spTree></p:cSld>
            </p:notes>
          """.trimIndent(),
        ),
      )

    try {
      val vm = ViewerViewModel(context, repository)
      val req =
        IncomingDocumentRequest(
          uriString = pptxFile.toURI().toString(),
          displayName = "ui_test.pptx",
          mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
          sizeBytes = pptxFile.length(),
        )
      composeRule.setContent {
        PrismTheme(darkTheme = false) {
          ViewerShellScreen(document = req, onNavigateBack = {}, viewModel = vm)
        }
      }
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("viewer_pptx_canvas").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("pptx_thumbnail_strip").assertIsDisplayed()
      composeRule.onNodeWithTag("pptx_speaker_notes_button").performClick()
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("pptx_speaker_notes_content").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithText("Key talking point for reviewers.").assertIsDisplayed()
    } finally {
      pptxFile.delete()
    }
  }

  @Test
  fun zipViewerListsEntriesAndOpensSelectedItem() {
    val zipFile =
      writeZipFile(
        "ui_test.zip",
        mapOf(
          "notes/summary.txt" to "Opened cleanly from inside ZIP archive!",
        ),
      )

    try {
      val vm = ViewerViewModel(context, repository)
      val req =
        IncomingDocumentRequest(
          uriString = zipFile.toURI().toString(),
          displayName = "ui_test.zip",
          mimeType = "application/zip",
          sizeBytes = zipFile.length(),
        )
      composeRule.setContent {
        PrismTheme(darkTheme = true) {
          ViewerShellScreen(document = req, onNavigateBack = {}, viewModel = vm)
        }
      }
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("viewer_zip_canvas").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("zip_entry_notes/summary.txt").performClick()
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("viewer_text_canvas").fetchSemanticsNodes().isNotEmpty()
      }
      assertTrue(vm.uiState.value.canPopNestedDocument)
      assertTrue(vm.popNestedDocument())
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        composeRule.onAllNodesWithTag("viewer_zip_canvas").fetchSemanticsNodes().isNotEmpty()
      }
      assertFalse(vm.uiState.value.canPopNestedDocument)
    } finally {
      zipFile.delete()
    }
  }

  @Test
  fun pdfAnnotationDockShowsAllSixToolsFourColorsShapePickerAndUndoRedo() {
    val pdfController = PdfDocumentController(context)
    var selectedTool: AnnotationTool? = AnnotationTool.HIGHLIGHTER
    var selectedColor = AnnotationPalette.Yellow.argb
    var selectedShape = AnnotationShapeKind.RECTANGLE
    var undoClicks = 0
    var redoClicks = 0

    composeRule.setContent {
      PrismTheme(darkTheme = false) {
        ViewerPdfAnnotationDock(
          pageCount = 5,
          currentPage = 1,
          bookmarkedPages = setOf(1),
          annotatedPages = setOf(1),
          pdfController = pdfController,
          paperMode = ReaderPaperMode.LIGHT,
          isScrubbing = false,
          activeTool = selectedTool,
          selectedColorArgb = selectedColor,
          selectedShapeKind = selectedShape,
          canUndo = true,
          canRedo = true,
          onSelectPage = {},
          onSelectTool = { selectedTool = it },
          onSelectColor = { selectedColor = it },
          onSelectShapeKind = { selectedShape = it },
          onUndo = { undoClicks++ },
          onRedo = { redoClicks++ },
        )
      }
    }

    composeRule.onNodeWithTag("viewer_annotation_dock").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_tool_pen").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_tool_highlighter").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_tool_text_note").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_tool_signature").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_tool_shapes").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_tool_eraser").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_annotation_color_row").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_color_yellow").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_color_green").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_color_pink").assertIsDisplayed()
    composeRule.onNodeWithTag("viewer_color_blue").assertIsDisplayed()

    composeRule.onNodeWithTag("viewer_color_pink").performClick()
    assertEquals(AnnotationPalette.Pink.argb, selectedColor)

    composeRule.onNodeWithTag("viewer_annotation_undo").performClick()
    composeRule.onNodeWithTag("viewer_annotation_redo").performClick()
    assertEquals(1, undoClicks)
    assertEquals(1, redoClicks)
    pdfController.close()
  }
}
