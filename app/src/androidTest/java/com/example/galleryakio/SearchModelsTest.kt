package com.example.galleryakio

import android.content.ContentUris
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The search models now come from Google Play services: fetches them the way MediaIndexer
 * does, then runs all three detectors on a few recent photos. Logs under "SearchModels".
 */
@RunWith(AndroidJUnit4::class)
class SearchModelsTest {
    @Test
    fun modelsDownloadAndDetect() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
        val faces = FaceDetection.getClient()
        val text = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val client = ModuleInstall.getClient(context)

        val before = Tasks.await(client.areModulesAvailable(labeler, faces, text)).areModulesAvailable()
        Log.i("SearchModels", "available before: $before")
        if (!before) {
            val done = CountDownLatch(1)
            val listener = InstallStatusListener { u ->
                Log.i("SearchModels", "install state ${u.installState} ${u.progressInfo?.bytesDownloaded}/${u.progressInfo?.totalBytesToDownload}")
                if (u.installState == ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED ||
                    u.installState == ModuleInstallStatusUpdate.InstallState.STATE_FAILED ||
                    u.installState == ModuleInstallStatusUpdate.InstallState.STATE_CANCELED
                ) done.countDown()
            }
            val request = ModuleInstallRequest.newBuilder().addApi(labeler).addApi(faces).addApi(text).setListener(listener).build()
            val response = Tasks.await(client.installModules(request))
            if (!response.areModulesAlreadyInstalled()) done.await(180, TimeUnit.SECONDS)
            client.unregisterListener(listener)
        }
        assertTrue(Tasks.await(client.areModulesAvailable(labeler, faces, text)).areModulesAvailable())

        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        var labelled = 0
        context.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            var n = 0
            while (c.moveToNext() && n < 5) {
                n++
                val uri = ContentUris.withAppendedId(collection, c.getLong(0))
                val bitmap = context.contentResolver.loadThumbnail(uri, Size(1024, 1024), null)
                val image = InputImage.fromBitmap(bitmap, 0)
                val labels = Tasks.await(labeler.process(image))
                val faceCount = Tasks.await(faces.process(image)).size
                val chars = Tasks.await(text.process(image)).text.length
                if (labels.isNotEmpty()) labelled++
                Log.i("SearchModels", "photo $n: ${labels.size} labels, $faceCount faces, $chars text chars")
            }
        }
        assertTrue("no photo got any label", labelled > 0)
    }
}
