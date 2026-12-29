package com.solo.music

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

private data class SoloTheme(
    val name: String,
    val background: Int,
    val surface: Int,
    val text: Int,
    val muted: Int,
    val accent: Int,
    val dark: Boolean
)

class MainActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http = OkHttpClient()
    private val catalog = MusicCatalog()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private lateinit var root: LinearLayout
    private lateinit var searchInput: EditText
    private var selectedTheme = "Midnight"
    private var selectedAccent = 0

    private val themes = listOf(
        SoloTheme("Midnight", 0xFF101018.toInt(), 0xFF1C1B27.toInt(), 0xFFFFFFFF.toInt(), 0xFFB8B2C7.toInt(), 0xFFB78CFF.toInt(), true),
        SoloTheme("Ocean", 0xFF071923.toInt(), 0xFF102B38.toInt(), 0xFFEAFBFF.toInt(), 0xFF9BBBC6.toInt(), 0xFF35C8D0.toInt(), true),
        SoloTheme("Forest", 0xFF101C16.toInt(), 0xFF1B2B21.toInt(), 0xFFF0FFF4.toInt(), 0xFFA9C2B0.toInt(), 0xFF73D69A.toInt(), true),
        SoloTheme("Sunset", 0xFF241410.toInt(), 0xFF382019.toInt(), 0xFFFFF4ED.toInt(), 0xFFD9B7A7.toInt(), 0xFFFF9A65.toInt(), true),
        SoloTheme("Light", 0xFFF5F3FA.toInt(), 0xFFFFFFFF.toInt(), 0xFF17131F.toInt(), 0xFF716B7A.toInt(), 0xFF7952B8.toInt(), false)
    )
    private val accentOptions = linkedMapOf(
        "Theme default" to 0,
        "Purple" to 0xFFB78CFF.toInt(),
        "Cyan" to 0xFF35C8D0.toInt(),
        "Green" to 0xFF73D69A.toInt(),
        "Orange" to 0xFFFF9A65.toInt(),
        "Pink" to 0xFFFF75B5.toInt()
    )
    private val theme: SoloTheme
        get() {
            val base = themes.firstOrNull { it.name == selectedTheme } ?: themes[0]
            return if (selectedAccent == 0) base else base.copy(accent = selectedAccent)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("solo_settings", MODE_PRIVATE)
        selectedTheme = prefs.getString("theme", "Midnight") ?: "Midnight"
        selectedAccent = prefs.getInt("accent", 0)
        buildUi()
        connectPlayer()
    }

    private fun buildUi() {
        val t = theme
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 16)
            setBackgroundColor(t.background)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "SOLO MUSIC"
            textSize = 25f
            setTypeface(null, Typeface.BOLD)
            setTextColor(t.text)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val themeButton = makeButton("THEME", t.surface, t.text) { showThemePicker() }
        val accentButton = makeButton("COLOUR", t.surface, t.text) { showAccentPicker() }
        header.addView(title)
        header.addView(themeButton)
        header.addView(accentButton)

        val subtitle = TextView(this).apply {
            text = "Your music. Your colours. Your control."
            textSize = 14f
            setTextColor(t.muted)
            setPadding(0, 4, 0, 18)
        }
        searchInput = EditText(this).apply {
            hint = "Search songs or artists"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(t.text)
            setHintTextColor(t.muted)
            backgroundTintList = ColorStateList.valueOf(t.accent)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    searchArchive(text.toString())
                    true
                } else false
            }
        }
        val searchButton = makeButton("SEARCH", t.accent, t.background) {
            searchArchive(searchInput.text.toString())
        }
        status = TextView(this).apply {
            text = "Search free, verified open-license music."
            setTextColor(t.muted)
            setPadding(0, 12, 0, 12)
        }
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(results) }
        root.addView(header)
        root.addView(subtitle)
        root.addView(searchInput)
        root.addView(searchButton)
        root.addView(status)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(makeButton("PLAY / PAUSE", t.surface, t.text) {
                player?.let { if (it.isPlaying) it.pause() else it.play() }
            })
        }
        root.addView(controls)
        setContentView(root)
    }

    private fun makeButton(label: String, background: Int, foreground: Int, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(foreground)
            backgroundTintList = ColorStateList.valueOf(background)
            setOnClickListener { action() }
        }
    }

    private fun showThemePicker() {
        val names = themes.map { it.name }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choose your Solo theme")
            .setSingleChoiceItems(names, themes.indexOfFirst { it.name == selectedTheme }) { dialog, which ->
                selectedTheme = themes[which].name
                getSharedPreferences("solo_settings", MODE_PRIVATE)
                    .edit().putString("theme", selectedTheme).apply()
                dialog.dismiss()
                buildUi()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun showAccentPicker() {
        val names = accentOptions.keys.toTypedArray()
        val selectedIndex = accentOptions.values.indexOf(selectedAccent).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Choose accent colour")
            .setSingleChoiceItems(names, selectedIndex) { dialog, which ->
                selectedAccent = accentOptions.values.elementAt(which)
                getSharedPreferences("solo_settings", MODE_PRIVATE)
                    .edit().putInt("accent", selectedAccent).apply()
                dialog.dismiss()
                buildUi()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun connectPlayer() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try { player = controllerFuture?.get() }
            catch (e: Exception) { status.text = "Player unavailable: ${e.message}" }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun searchArchive(query: String) {
        if (query.isBlank()) {
            status.text = "Type a song or artist name first."
            return
        }
        status.text = "Searching open-license music sources..."
        results.removeAllViews()
        scope.launch {
            try {
                val (tracks, errors) = catalog.search(query)
                results.removeAllViews()
                status.text = if (tracks.isEmpty()) {
                    "No verified open-license tracks found. " + errors.joinToString(" · ")
                } else {
                    "Found ${tracks.size} verified open-license tracks from Openverse, Internet Archive and Wikimedia Commons."
                }
                for (track in tracks) {
                    val card = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, 8, 0, 12)
                    }
                    val title = TextView(this@MainActivity).apply {
                        text = track.title
                        textSize = 16f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(theme.text)
                    }
                    val details = TextView(this@MainActivity).apply {
                        text = "${track.creator}\n${track.source}\nLicense: ${track.license}"
                        textSize = 12f
                        setTextColor(theme.muted)
                        setPadding(0, 3, 0, 4)
                    }
                    val actions = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val play = makeButton("PLAY", theme.accent, theme.background) {
                        playTrack(track)
                    }
                    val source = makeButton("SOURCE", theme.surface, theme.text) {
                        openExternalLink("Source", track.landingUrl)
                    }
                    val license = makeButton("LICENSE", theme.surface, theme.text) {
                        openExternalLink("License", track.licenseUrl)
                    }
                    actions.addView(play, LinearLayout.LayoutParams(0, -2, 1f))
                    actions.addView(source, LinearLayout.LayoutParams(0, -2, 1f))
                    actions.addView(license, LinearLayout.LayoutParams(0, -2, 1f))
                    card.addView(title)
                    card.addView(details)
                    card.addView(actions)
                    results.addView(card)
                }
                if (errors.isNotEmpty()) {
                    status.text = status.text.toString() + "\nSome sources unavailable: " + errors.joinToString(" · ")
                }
            } catch (e: Exception) {
                status.text = "Search error: ${e.message ?: "Unknown error"}"
            }
        }
    }

    private fun openExternalLink(label: String, value: String) {
        val uri = runCatching { Uri.parse(value) }.getOrNull()
        if (uri == null || uri.scheme != "https" || uri.host.isNullOrBlank()) {
            status.text = "$label link is unavailable."
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            status.text = "No browser available to open $label link."
        }
    }

    private fun playTrack(track: MusicTrack) {
        val activePlayer = player
        if (activePlayer == null) {
            status.text = "Player is still starting. Try again in a moment."
            return
        }
        status.text = "Loading: ${track.title}"
        val mediaItem = MediaItem.Builder()
            .setUri(track.audioUrl)
            .setMediaId(track.id)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.creator)
                    .setAlbumTitle(track.source)
                    .build()
            )
            .build()
        activePlayer.setMediaItem(mediaItem)
        activePlayer.prepare()
        activePlayer.play()
        status.text = "Playing: ${track.title}\n${track.source} · ${track.license}"
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        scope.cancel()
        super.onDestroy()
    }
}