package com.solo.music

import android.content.ComponentName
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
            text = "Search Internet Archive's open audio collection."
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
        status.text = "Searching open audio..."
        results.removeAllViews()
        scope.launch {
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val request = Request.Builder()
                    .url("https://archive.org/advancedsearch.php?q=mediatype%3Aaudio%20AND%20($encoded)&fl[]=identifier,title,creator&rows=20&page=1&output=json")
                    .build()
                val body = withContext(Dispatchers.IO) {
                    http.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("Search failed: ${response.code}")
                        response.body?.string() ?: error("Empty response")
                    }
                }
                val docs = JSONObject(body).getJSONObject("response").getJSONArray("docs")
                status.text = "Found ${docs.length()} open-audio results."
                for (i in 0 until docs.length()) {
                    val item = docs.getJSONObject(i)
                    val id = item.optString("identifier")
                    val name = item.optString("title", id)
                    val creator = item.optString("creator", "Unknown artist")
                    val row = makeButton("$name\n$creator", theme.surface, theme.text) {
                        playArchiveItem(id, name)
                    }
                    results.addView(row)
                }
            } catch (e: Exception) {
                status.text = "Search error: ${e.message}"
            }
        }
    }

    private fun playArchiveItem(identifier: String, title: String) {
        status.text = "Loading $title..."
        scope.launch {
            try {
                val request = Request.Builder()
                    .url("https://archive.org/metadata/$identifier")
                    .build()
                val body = withContext(Dispatchers.IO) {
                    http.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("Metadata failed: ${response.code}")
                        response.body?.string() ?: error("Empty metadata")
                    }
                }
                val files = JSONObject(body).getJSONArray("files")
                var audioUrl: String? = null
                for (i in 0 until files.length()) {
                    val file = files.getJSONObject(i)
                    val name = file.optString("name")
                    val format = file.optString("format").lowercase()
                    if (format.contains("mp3") || name.endsWith(".mp3", true) ||
                        name.endsWith(".ogg", true) || name.endsWith(".m4a", true)) {
                        audioUrl = "https://archive.org/download/$identifier/${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}"
                        break
                    }
                }
                val url = audioUrl ?: error("No supported audio file found.")
                val mediaItem = MediaItem.Builder().setUri(url).setMediaId(identifier)
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder().setTitle(title).build()
                    ).build()
                player?.setMediaItem(mediaItem)
                player?.prepare()
                player?.play()
                status.text = "Playing: $title"
            } catch (e: Exception) {
                status.text = "Playback error: ${e.message}"
            }
        }
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        scope.cancel()
        super.onDestroy()
    }
}