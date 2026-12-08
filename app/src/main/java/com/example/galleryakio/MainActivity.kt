package com.example.galleryakio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import com.example.galleryakio.data.MediaItem
import com.example.galleryakio.data.MediaType
import com.example.galleryakio.ui.GalleryNavHost
import com.example.galleryakio.ui.components.GlassOverlayHost
import com.example.galleryakio.ui.components.GridLayout
import com.example.galleryakio.ui.components.LocalGridLayout
import com.example.galleryakio.ui.GalleryViewModel
import com.example.galleryakio.ui.theme.CqMono
import com.example.galleryakio.ui.theme.GalleryTheme
import com.example.galleryakio.ui.theme.LocalCustomColors

class MainActivity : ComponentActivity() {
    private val viewModel: GalleryViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFromIntent(intent)
    }

    private fun openFromIntent(intent: Intent?) {
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        viewModel.openExternal(externalItem(uri, intent.type), uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Start the MediaStore query now, in parallel with inflating the first frame.
        if (hasMediaAccess(this)) viewModel.start()
        // Only on a fresh start: after rotation or process death the nav state already has it.
        if (savedInstanceState == null) openFromIntent(intent)
        // Keep the launch splash up until the library is read (at most HOLD_SPLASH_MS), so the
        // app opens straight onto the grid instead of flashing "Loading..." and empty tiles first.
        // A photo opened from another app doesn't need the library, so it isn't held.
        if (hasMediaAccess(this) && intent?.action != Intent.ACTION_VIEW) holdFirstDraw {
            !viewModel.library.value.isLoading
        }
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            GalleryTheme(theme = settings.theme, darkMode = settings.darkMode) {
                val background = MaterialTheme.colorScheme.background
                DisposableEffect(settings.darkMode, background) {
                    val style = if (settings.darkMode) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    window.decorView.setBackgroundColor(background.toArgb())
                    onDispose { }
                }
                val groupByAdded = settings.sortOption == com.example.galleryakio.data.SortOption.DATE_ADDED
                val gridLayout = remember(settings.gridStyle, settings.gridSpacing, settings.showDateHeaders, settings.showVideoDuration, groupByAdded) {
                    GridLayout(
                        style = settings.gridStyle,
                        spacing = settings.gridSpacing.resolve(settings.gridStyle),
                        showDateHeaders = settings.showDateHeaders,
                        showVideoDuration = settings.showVideoDuration,
                        groupByAdded = groupByAdded,
                        onColumnsChange = viewModel.settingsRepo::setGridColumns,
                    )
                }
                CompositionLocalProvider(LocalGridLayout provides gridLayout) {
                    GlassOverlayHost {
                        PermissionGate(onGranted = viewModel::start) {
                            GalleryNavHost(viewModel)
                        }
                    }
                }
            }
        }
    }
}

private const val HOLD_SPLASH_MS = 700L

/** Skips drawing (so the system splash stays) until [ready] or [HOLD_SPLASH_MS] has passed. */
private fun ComponentActivity.holdFirstDraw(ready: () -> Boolean) {
    val content = findViewById<View>(android.R.id.content)
    val since = SystemClock.uptimeMillis()
    content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            val go = ready() || SystemClock.uptimeMillis() - since > HOLD_SPLASH_MS
            if (go) content.viewTreeObserver.removeOnPreDrawListener(this)
            return go
        }
    })
}

private fun ComponentActivity.externalItem(uri: Uri, type: String?): MediaItem {
    val name = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    val mime = type ?: contentResolver.getType(uri) ?: ""
    val now = System.currentTimeMillis()
    return MediaItem(
        // Clear of MediaStore's ids, which are positive.
        id = -1L - (uri.toString().hashCode().toLong() and 0x7FFFFFFFL),
        uri = uri,
        displayName = name,
        type = if (mime.startsWith("video/")) MediaType.VIDEO else MediaType.PHOTO,
        dateAdded = now,
        dateTaken = now,
        dateModified = now,
        size = 0,
        mimeType = mime,
        relativePath = "",
        bucketName = "",
    )
}

private val mediaPermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private fun hasMediaAccess(context: Context): Boolean {
    val full = mediaPermissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    // Android 14 "selected photos only" still lets the gallery show what the user picked.
    val partial = Build.VERSION.SDK_INT >= 34 && ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    ) == PackageManager.PERMISSION_GRANTED
    return full || partial
}

@Composable
private fun PermissionGate(onGranted: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    fun hasAccess() = hasMediaAccess(context)

    var granted by remember { mutableStateOf(hasAccess()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasAccess()
    }

    if (granted) {
        LaunchedEffect(Unit) { onGranted() }
        content()
    } else {
        PermissionScreen(onRequest = {
            val request = if (Build.VERSION.SDK_INT >= 34) mediaPermissions + Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            else mediaPermissions
            launcher.launch(request)
        })
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painterResource(R.drawable.secure),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text("GALLERYAKIO", fontFamily = CqMono, fontSize = 32.sp, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp))
        Text(
            "Your photos, your memories, your privacy",
            textAlign = TextAlign.Center,
            color = LocalCustomColors.current.unselectedItem,
        )
        Spacer(Modifier.height(40.dp))
        Button(
            onClick = onRequest,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text("ALLOW ACCESS", fontFamily = CqMono, fontSize = 16.sp)
        }
    }
}
