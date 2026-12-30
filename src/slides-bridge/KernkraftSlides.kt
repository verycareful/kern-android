// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.nio.ByteBuffer

/**
 * Kotlin side of kernkraft's slides engine. Each `nativeXxx` declaration is bound by name to the
 * `Java_dev_kern_slidesbridge_KernkraftSlides_nativeXxx` export of `libkernkraft_jni.so` (see README.md in this folder).
 * Every call is one JSON object in and one out; [KernkraftDeck] builds the requests and reads the answers.
 */
object KernkraftSlides {

    private const val LIBRARY = "kernkraft_jni"

    /** Whether the library is in this build. It loads on first use. */
    val available: Boolean by lazy { runCatching { System.loadLibrary(LIBRARY) }.isSuccess }

    @JvmStatic external fun nativeInit(request: String): String

    @JvmStatic external fun nativeSetSystemFonts(request: String): String

    @JvmStatic external fun nativeOpen(request: String): String

    @JvmStatic external fun nativeClose(request: String): String

    @JvmStatic external fun nativeInsertModel(request: String): String

    @JvmStatic external fun nativeInsertMedia(request: String): String

    @JvmStatic external fun nativeSetPoster(request: String): String

    @JvmStatic external fun nativeEmbeddedFile(request: String): String

    @JvmStatic external fun nativeSaveEmbedded(request: String): String

    @JvmStatic external fun nativePictureFill(request: String): String

    @JvmStatic external fun nativePictureBullet(request: String): String

    @JvmStatic external fun nativeModelInfo(request: String): String

    @JvmStatic external fun nativeModelPicture(request: String, buffer: ByteBuffer): String

    @JvmStatic external fun nativeSlide(request: String): String

    @JvmStatic external fun nativeRender(request: String, buffer: ByteBuffer): String

    @JvmStatic external fun nativeThumbnail(request: String, buffer: ByteBuffer): String

    @JvmStatic external fun nativeCancelJob(request: String): String

    @JvmStatic external fun nativeTryGpuAgain(request: String): String

    @JvmStatic external fun nativeParagraphs(request: String): String

    @JvmStatic external fun nativeHit(request: String): String

    @JvmStatic external fun nativeHitLayer(request: String): String

    @JvmStatic external fun nativeCaret(request: String): String

    @JvmStatic external fun nativeSelection(request: String): String

    /** Checks a slide with the checker of the spell bridge, its words and dictionaries. */
    @JvmStatic external fun nativeSpelling(request: String): String

    @JvmStatic external fun nativeMoveCaret(request: String): String

    @JvmStatic external fun nativeSelectionStyle(request: String): String

    @JvmStatic external fun nativeCompose(request: String): String

    @JvmStatic external fun nativeCommit(request: String): String

    @JvmStatic external fun nativeEdit(request: String): String

    @JvmStatic external fun nativeUndo(request: String): String

    @JvmStatic external fun nativeRedo(request: String): String

    @JvmStatic external fun nativeSave(request: String): String

    @JvmStatic external fun nativeMacros(request: String): String

    /** [screen] is given each of the macro's events through its `String? exchange(String)` while it runs. */
    @JvmStatic external fun nativeRunMacro(request: String, screen: Any): String

    @JvmStatic external fun nativeStopMacro(request: String): String

    @JvmStatic external fun nativeSetPassword(request: String): String

    @JvmStatic external fun nativeExportPdf(request: String): String

    @JvmStatic external fun nativeExportPicture(request: String): String

    @JvmStatic external fun nativeObjects(request: String): String

    @JvmStatic external fun nativeObjectDetails(request: String): String

    @JvmStatic external fun nativeCopy(request: String): String

    @JvmStatic external fun nativeCopyStyle(request: String): String

    @JvmStatic external fun nativeGuides(request: String): String

    @JvmStatic external fun nativeInsertPicture(request: String): String

    @JvmStatic external fun nativeComments(request: String): String

    @JvmStatic external fun nativeDiagramGallery(request: String): String

    @JvmStatic external fun nativeDiagram(request: String): String

    @JvmStatic external fun nativeChartData(request: String): String

    @JvmStatic external fun nativeDesign(request: String): String

    @JvmStatic external fun nativeHeaderFooter(request: String): String

    @JvmStatic external fun nativeLayouts(request: String): String

    @JvmStatic external fun nativeThemes(request: String): String

    @JvmStatic external fun nativeNewDeck(request: String): String

    @JvmStatic external fun nativeShow(request: String): String

    @JvmStatic external fun nativeFrame(request: String): String

    @JvmStatic external fun nativeAnimations(request: String): String

    @JvmStatic external fun nativeMedia(request: String): String

    @JvmStatic external fun nativeMediaBytes(request: String, buffer: ByteBuffer): String

    @JvmStatic external fun nativeTransition(request: String): String

    @JvmStatic external fun nativeStill(request: String, buffer: ByteBuffer): String

    @JvmStatic external fun nativeMorphPicture(request: String, buffer: ByteBuffer): String

    @JvmStatic external fun nativeAddCaption(request: String): String

    @JvmStatic external fun nativeCaption(request: String, buffer: ByteBuffer): String
}
