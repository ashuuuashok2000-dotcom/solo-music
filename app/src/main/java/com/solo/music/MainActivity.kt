package com.solo.music

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import android.text.InputType
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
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
    private val extensionRuntime = ExtensionProviderRuntime()
    private lateinit var playlistStore: PlaylistStore
    private lateinit var profileStore: LocalProfileStore
    private lateinit var extensionStore: ExtensionStore
    private var pendingAvatarUri = ""
    private var profilePreview: ImageView? = null
    private var pendingExportJson: String? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private lateinit var root: LinearLayout
    private lateinit var searchInput: EditText
    private var selectedTheme = "Midnight"
    private var selectedAccent = 0
    private var shuffleEnabled = false
    private var repeatMode = Player.REPEAT_MODE_OFF
    private lateinit var shuffleButton: Button
    private lateinit var repeatButton: Button
    private lateinit var nowPlayingTitle: TextView
    private lateinit var nowPlayingArtist: TextView
    private var currentTrack: MusicTrack? = null
    private var lastSearchTracks: List<MusicTrack> = emptyList()
    private var currentTab = "HOME"
    private var playerOriginTab = "HOME"
    private var detailTitle = ""
    private var detailSubtitle = ""
    private var detailTracks: List<MusicTrack> = emptyList()
    private var detailArtworkUrl = ""
    private var detailOriginTab = "SEARCH"
    private var detailPlaylistId: Long? = null
    private var activeSearchJob: Job? = null
    private lateinit var contentHost: LinearLayout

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
            val extensionTheme = if (::extensionStore.isInitialized && selectedTheme.startsWith("extension:")) {
                extensionStore.themePacks().firstOrNull { "extension:" + it.id == selectedTheme }
            } else null
            val base = extensionTheme?.let {
                SoloTheme(it.name, it.background, it.surface, it.text, it.muted, it.accent, true)
            } ?: (themes.firstOrNull { it.name == selectedTheme } ?: themes[0])
            return if (selectedAccent == 0) base else base.copy(accent = selectedAccent)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("solo_settings", MODE_PRIVATE)
        selectedTheme = prefs.getString("theme", "Midnight") ?: "Midnight"
        selectedAccent = prefs.getInt("accent", 0)
        playlistStore = PlaylistStore(this)
        profileStore = LocalProfileStore(this)
        extensionStore = ExtensionStore(this)
        if (!profileStore.hasProfile()) showOnboardingScreen()
        else buildUi()
        connectPlayer()
    }

    private fun buildUi() {
        val t = theme
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(8))
            setBackgroundColor(t.background)
        }
        status = TextView(this)
        if (currentTab != "PLAYER") {
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(5), dp(2), dp(14))
            }
            val brand = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            brand.addView(ImageView(this).apply {
                setImageResource(R.drawable.solo_logo)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(5), dp(5), dp(5), dp(5))
                background = GradientDrawable().apply {
                    setColor(0xFFEFEFEF.toInt())
                    cornerRadius = dp(10).toFloat()
                }
                contentDescription = "Solo Music logo"
            }, LinearLayout.LayoutParams(dp(42), dp(42)))
            val brandText = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, 0, 0)
            }
            brandText.addView(TextView(this).apply {
                text = "SOLO MUSIC"; textSize = 19f; letterSpacing = 0.06f
                setTypeface(null, Typeface.BOLD); setTextColor(t.text)
            })
            brandText.addView(TextView(this).apply {
                text = "MUSIC FOR YOUR MOMENTS"; textSize = 9f
                letterSpacing = 0.13f; setTextColor(t.muted)
            })
            brand.addView(brandText)
            header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
            val profile = profileStore.profile()
            header.addView(ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(t.surface); setStroke(dp(1), t.accent)
                }
                clipToOutline = true
                if (!profile?.avatarUri.isNullOrBlank()) runCatching { setImageURI(Uri.parse(profile?.avatarUri)) }
                else { setImageResource(android.R.drawable.ic_menu_myplaces); imageTintList = ColorStateList.valueOf(t.text) }
                contentDescription = "Open local profile"
                setOnClickListener { currentTab = "PROFILE"; buildUi() }
            })
            root.addView(header)
        }
        contentHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        root.addView(contentHost)
        if (currentTab != "PLAYER" && currentTrack != null) {
            val mini = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(8), dp(8), dp(8))
                background = glassBackground(t.surface, 14)
                isClickable = true; isFocusable = true
                setOnClickListener { openNowPlaying() }
            }
            mini.addView(TextView(this).apply {
                text = "♫"; textSize = 22f; gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(t.accent, 0xFF34304D.toInt())).apply { cornerRadius = dp(9).toFloat() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(5), 0) }
            nowPlayingTitle = TextView(this).apply {
                text = currentTrack?.title ?: "Nothing playing"; textSize = 12f
                setTypeface(null, Typeface.BOLD); setTextColor(t.text); maxLines = 1
            }
            nowPlayingArtist = TextView(this).apply {
                text = currentTrack?.creator ?: "Solo Music"; textSize = 10f
                setTextColor(t.muted); maxLines = 1
            }
            info.addView(nowPlayingTitle); info.addView(nowPlayingArtist)
            mini.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            mini.addView(TextView(this).apply {
                text = if (player?.isPlaying == true) "Ⅱ" else "▶"
                textSize = 22f; setTextColor(t.text); setPadding(dp(10), dp(5), dp(10), dp(5))
                setOnClickListener { player?.let { p -> if (p.isPlaying) p.pause() else p.play() }; buildUi() }
            })
            root.addView(mini, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            refreshNowPlaying()
        }
        if (currentTab != "PLAYER") {
            val activeTab = when (currentTab) {
                "ALBUMS", "ARTISTS", "LIKED", "PLAYLIST_DETAIL", "GROUP_DETAIL", "LANGUAGES" -> "LIBRARY"
                "PROFILE" -> "SETTINGS"
                else -> currentTab
            }
            val nav = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(7), dp(8), dp(7))
                background = navigationGlassBackground()
                elevation = dp(18).toFloat()
                clipToOutline = true
                alpha = 0f
                translationY = dp(12).toFloat()
                animate().alpha(1f).translationY(0f).setDuration(360)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.7f)).start()
            }
            listOf("HOME" to "⌂", "SEARCH" to "⌕", "LIBRARY" to "▤", "SETTINGS" to "⚙").forEach { item ->
                val selected = activeTab == item.first
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = if (selected) navigationSelectedGlassBackground() else null
                    setPadding(dp(5), dp(7), dp(5), dp(6))
                    isClickable = true
                    isFocusable = true
                    scaleX = if (selected) 1f else 0.97f
                    scaleY = if (selected) 1f else 0.97f
                    setOnClickListener {
                        if (currentTab != item.first) {
                            animate().cancel()
                            animate().scaleX(0.94f).scaleY(0.94f).setDuration(75)
                                .withEndAction {
                                    currentTab = item.first
                                    buildUi()
                                }.start()
                        }
                    }
                }
                val icon = TextView(this).apply {
                    text = item.second
                    textSize = 23f
                    gravity = Gravity.CENTER
                    setTextColor(if (selected) 0xFFFFFFFF.toInt() else t.muted)
                    setShadowLayer(if (selected) 9f else 0f, 0f, 1f, 0x8878CFFF.toInt())
                }
                cell.addView(icon)
                cell.addView(TextView(this).apply {
                    text = item.first.lowercase().replaceFirstChar { it.uppercase() }
                    textSize = 9f
                    gravity = Gravity.CENTER
                    setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (selected) 0xFFFFFFFF.toInt() else t.muted)
                    letterSpacing = 0.025f
                })
                nav.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                })
                if (selected) {
                    cell.alpha = 0f
                    cell.translationY = dp(5).toFloat()
                    cell.animate().alpha(1f).translationY(0f).setDuration(420)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.15f)).start()
                    icon.scaleX = 0.72f
                    icon.scaleY = 0.72f
                    icon.animate().scaleX(1f).scaleY(1f).setStartDelay(70).setDuration(430)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.8f)).start()
                }
            }
            root.addView(nav, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(5)
                bottomMargin = dp(3)
            })
        }
        setContentView(root)
        renderCurrentTab()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun imageBanner(url: String, title: String, subtitle: String, height: Int, action: (() -> Unit)? = null): FrameLayout {
        val frame = FrameLayout(this).apply {
            background = roundedBackground(theme.surface, 20)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(-1, dp(height)).apply {
                bottomMargin = dp(12)
                topMargin = dp(10)
            }
            if (action != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        ArtworkLoader.load(image, url)
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        val shade = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xE9000000.toInt(), 0x66000000, 0x08000000))
        }
        frame.addView(shade, FrameLayout.LayoutParams(-1, -1))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(17), dp(14), dp(17), dp(16))
        }
        copy.addView(TextView(this).apply {
            text = title
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 2
        })
        copy.addView(TextView(this).apply {
            text = subtitle
            textSize = 11f
            setTextColor(0xFFEDEAF4.toInt())
            setPadding(0, dp(4), 0, 0)
            maxLines = 2
        })
        frame.addView(copy, FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM or Gravity.START))
        return frame
    }

    private fun renderCurrentTab() {
        contentHost.removeAllViews()
        when (currentTab) {
            "SEARCH" -> renderSearchTab()
            "LIBRARY" -> renderLibraryTab()
            "SETTINGS" -> renderSettingsTab()
            "PLAYER" -> renderPlayerTab()
            "ALBUMS" -> renderAlbumsTab()
            "ARTISTS" -> renderArtistsTab()
            "LANGUAGES" -> renderLanguagesTab()
            "LIKED" -> renderLikedSongsTab()
            "PLAYLIST_DETAIL" -> renderPlaylistDetailTab()
            "GROUP_DETAIL" -> renderGroupDetailTab()
            "PROFILE" -> renderProfileTab()
            else -> renderHomeTab()
        }
    }

    private fun sectionTitle(label: String): TextView = TextView(this).apply {
        text = label; textSize = 18f; setTypeface(null, Typeface.BOLD)
        setTextColor(theme.text); setPadding(0, dp(18), 0, dp(10))
    }

    private fun addHomeCard(parent: LinearLayout, title: String, subtitle: String, actionLabel: String, action: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(15), dp(16), dp(14))
            background = glassBackground(theme.surface, 18)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        card.addView(TextView(this).apply {
            text = title; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(theme.text)
        })
        card.addView(TextView(this).apply {
            text = subtitle; textSize = 12f; setTextColor(theme.muted); setPadding(0, dp(5), 0, dp(12))
        })
        card.addView(makeButton(actionLabel, theme.accent, theme.background, action))
        parent.addView(card)
    }

    private fun addPlaylistTile(parent: LinearLayout, title: String, subtitle: String, color: Int, action: () -> Unit) {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = glassBackground(theme.surface, 16)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        tile.addView(TextView(this).apply {
            text = "♫"; textSize = 26f; gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(color, theme.accent)).apply { cornerRadius = dp(12).toFloat() }
        }, LinearLayout.LayoutParams(-1, dp(76)))
        tile.addView(TextView(this).apply {
            text = title; textSize = 13f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.text); maxLines = 1; setPadding(0, dp(9), 0, dp(2))
        })
        tile.addView(TextView(this).apply {
            text = subtitle; textSize = 10f; setTextColor(theme.muted); maxLines = 1
        })
        parent.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginEnd = dp(8); bottomMargin = dp(8)
        })
    }

    private fun renderHomeTab() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(TextView(this).apply {
            text = "Good evening"; textSize = 27f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.text); setPadding(dp(2), dp(10), 0, dp(2))
        })
        page.addView(TextView(this).apply {
            text = "Find something that feels right."; textSize = 12f
            setTextColor(theme.muted); setPadding(dp(2), 0, 0, dp(12))
        })
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("All", "Music", "Tamil").forEachIndexed { index, label ->
            filters.addView(TextView(this).apply {
                text = label; textSize = 11f; gravity = Gravity.CENTER
                setPadding(dp(15), dp(8), dp(15), dp(8))
                setTextColor(if (index == 0) theme.background else theme.text)
                background = roundedBackground(if (index == 0) theme.accent else theme.surface, 20)
                setOnClickListener {
                    if (label == "Tamil") {
                        currentTab = "SEARCH"; buildUi()
                        searchInput.setText("Tamil"); searchArchive("Tamil")
                    } else if (label == "Music") { currentTab = "SEARCH"; buildUi() }
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        page.addView(filters)
        page.addView(imageBanner(
            "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?auto=format&fit=crop&w=1200&q=85",
            "Your sound. Your space.",
            "A premium music home, built around your discoveries.",
            158
        ) {
            currentTab = "SEARCH"
            buildUi()
        })
        page.addView(imageBanner("https://images.unsplash.com/photo-1506157786151-b8491531f063?auto=format&fit=crop&w=900&q=85", "Liked Songs", "${playlistStore.listLikedTracks().size} tracks saved to your collection", 104) { currentTab = "LIKED"; buildUi() })
        val playlists = playlistStore.listPlaylists()
        val shortcuts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rows = listOf(
            ("Tamil discovery" to "Explore Tamil music"),
            ("Your playlists" to (playlists.size.toString() + " saved")),
            ("Albums" to "Browse collections"),
            ("Extensions" to "Add music sources")
        )
        rows.chunked(2).forEachIndexed { rowIndex, pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { col, item ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = glassBackground(theme.surface, 11)
                    setPadding(dp(8), dp(7), dp(7), dp(7))
                    setOnClickListener {
                        when (rowIndex * 2 + col) {
                            0 -> { currentTab = "SEARCH"; buildUi(); searchInput.setText("Tamil"); searchArchive("Tamil") }
                            1 -> showPlaylists()
                            2 -> { currentTab = "LIBRARY"; buildUi(); showAlbums() }
                            else -> { currentTab = "SETTINGS"; buildUi(); showExtensions() }
                        }
                    }
                }
                tile.addView(TextView(this).apply {
                    text = "♫"; textSize = 20f; gravity = Gravity.CENTER
                    setTextColor(0xFFFFFFFF.toInt())
                    background = roundedBackground(listOf(0xFF68469C.toInt(), 0xFF9B456C.toInt(), 0xFF286B78.toInt(), 0xFF557B48.toInt())[rowIndex * 2 + col], 8)
                }, LinearLayout.LayoutParams(dp(42), dp(42)))
                tile.addView(TextView(this).apply {
                    text = item.first + "\n" + item.second; textSize = 10f
                    setTypeface(null, Typeface.BOLD); setTextColor(theme.text)
                    setPadding(dp(8), 0, 0, 0); maxLines = 2
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(tile, LinearLayout.LayoutParams(0, dp(60), 1f).apply {
                    marginEnd = dp(6); bottomMargin = dp(6)
                })
            }
            shortcuts.addView(row)
        }
        page.addView(shortcuts)
        page.addView(sectionTitle("Made for your mood"))
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(17), dp(18), dp(17))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF57366F.toInt(), 0xFF20263D.toInt(), 0xFF17232C.toInt())).apply { cornerRadius = dp(20).toFloat() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        hero.addView(TextView(this).apply {
            text = "SOLO SELECTS  ·  TAMIL FIRST"; textSize = 9f; letterSpacing = 0.12f
            setTypeface(null, Typeface.BOLD); setTextColor(0xFFE7D9FF.toInt())
        })
        hero.addView(TextView(this).apply {
            text = "Your next favourite starts here."; textSize = 21f
            setTypeface(null, Typeface.BOLD); setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, dp(7), 0, dp(5))
        })
        hero.addView(TextView(this).apply {
            text = "Discover Tamil, Hindi, Malayalam, Telugu and more from verified open-license catalogs."
            textSize = 11f; setTextColor(0xFFE4DFEC.toInt())
        })
        hero.addView(makeButton("EXPLORE TAMIL MUSIC", 0xFFFFFFFF.toInt(), 0xFF292039.toInt()) {
            currentTab = "SEARCH"; buildUi(); searchInput.setText("Tamil"); searchArchive("Tamil")
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
        page.addView(hero)
        if (lastSearchTracks.isNotEmpty()) {
            page.addView(sectionTitle("Recently discovered"))
            lastSearchTracks.take(6).forEach { addTrackRow(page, it) }
        } else {
            page.addView(sectionTitle("Start listening"))
            page.addView(TextView(this).apply {
                text = "Search for a song, artist or album. Your discoveries will appear here."
                textSize = 12f; setTextColor(theme.muted); setPadding(dp(2), 0, dp(2), dp(14))
            })
        }
        contentHost.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(-1, -1))
    }

    private fun renderSearchTab() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(18))
        }
        page.addView(TextView(this).apply {
            text = "Discover"
            textSize = 29f
            setTypeface(null, Typeface.BOLD)
            setTextColor(theme.text)
            setPadding(dp(2), dp(8), 0, dp(2))
        })
        page.addView(TextView(this).apply {
            text = "Songs, artists, albums and sounds"
            textSize = 12f
            setTextColor(theme.muted)
            setPadding(dp(2), 0, 0, dp(14))
        })

        val searchPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassBackground(theme.surface, 17)
            setPadding(dp(12), dp(5), dp(7), dp(5))
        }
        searchInput = EditText(this).apply {
            hint = "What do you want to hear?"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(theme.text)
            setHintTextColor(theme.muted)
            textSize = 14f
            background = null
            setPadding(dp(5), dp(10), dp(5), dp(10))
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    searchArchive(text.toString())
                    true
                } else false
            }
        }
        searchPanel.addView(TextView(this).apply {
            text = "⌕"
            textSize = 24f
            setTextColor(theme.muted)
        }, LinearLayout.LayoutParams(dp(30), -2))
        searchPanel.addView(searchInput, LinearLayout.LayoutParams(0, -2, 1f))
        searchPanel.addView(TextView(this).apply {
            text = "×"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(theme.muted)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            contentDescription = "Clear search"
            setOnClickListener {
                activeSearchJob?.cancel()
                searchInput.setText("")
                results.removeAllViews()
                status.text = "Search for a song, artist or album."
            }
        })
        page.addView(searchPanel)
        val searchActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        searchActions.addView(makeButton("SEARCH MUSIC", theme.accent, theme.background) {
            searchArchive(searchInput.text.toString())
        }, LinearLayout.LayoutParams(0, -2, 1f).apply {
            topMargin = dp(9)
            bottomMargin = dp(7)
            marginEnd = dp(6)
        })
        searchActions.addView(makeButton("YOUTUBE MUSIC", theme.surface, theme.text) {
            openYouTubeSearch(searchInput.text.toString())
        }, LinearLayout.LayoutParams(0, -2, 1f).apply {
            topMargin = dp(9)
            bottomMargin = dp(7)
        })
        page.addView(searchActions)
        page.addView(TextView(this).apply {
            text = "YouTube Music opens through its official app or website. Solo Music does not extract or bypass protected audio streams."
            textSize = 10f
            setTextColor(theme.muted)
            setPadding(dp(3), 0, dp(3), dp(7))
        })

        page.addView(sectionTitle("Explore by language"))
        val categories = listOf(
            "Tamil" to 0xFF8A3D62.toInt(), "Hindi" to 0xFFB36B32.toInt(),
            "Malayalam" to 0xFF28765C.toInt(), "Telugu" to 0xFF375E9A.toInt(),
            "Kannada" to 0xFF75529A.toInt(), "English" to 0xFF286B78.toInt()
        )
        val categoryImages = mapOf(
            "Tamil" to "https://images.unsplash.com/photo-1516280440614-37939bbacd81?auto=format&fit=crop&w=700&q=80",
            "Hindi" to "https://images.unsplash.com/photo-1511379938547-c1f69419868d?auto=format&fit=crop&w=700&q=80",
            "Malayalam" to "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?auto=format&fit=crop&w=700&q=80",
            "Telugu" to "https://images.unsplash.com/photo-1506157786151-b8491531f063?auto=format&fit=crop&w=700&q=80",
            "Kannada" to "https://images.unsplash.com/photo-1493225457124-a3eb161ffa5f?auto=format&fit=crop&w=700&q=80",
            "English" to "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?auto=format&fit=crop&w=700&q=80"
        )
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        categories.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { item ->
                val tile = FrameLayout(this).apply {
                    background = roundedBackground(item.second, 15)
                    clipToOutline = true
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        searchInput.setText(item.first)
                        searchArchive(item.first)
                    }
                }
                val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                ArtworkLoader.load(image, categoryImages[item.first].orEmpty())
                tile.addView(image, FrameLayout.LayoutParams(-1, -1))
                tile.addView(View(this).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                        intArrayOf(0xE9000000.toInt(), 0x22000000))
                }, FrameLayout.LayoutParams(-1, -1))
                tile.addView(TextView(this).apply {
                    text = item.first
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(0xFFFFFFFF.toInt())
                    gravity = Gravity.BOTTOM or Gravity.START
                    setPadding(dp(13), dp(12), dp(8), dp(12))
                }, FrameLayout.LayoutParams(-1, -1))
                row.addView(tile, LinearLayout.LayoutParams(0, dp(96), 1f).apply {
                    marginEnd = dp(7)
                    bottomMargin = dp(7)
                })
            }
            grid.addView(row)
        }
        page.addView(grid)
        status = TextView(this).apply {
            text = "Verified open-license catalogs · No ads"
            textSize = 11f
            setTextColor(theme.muted)
            setPadding(dp(2), dp(8), 0, dp(9))
        }
        page.addView(status)
        results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(12))
        }
        if (lastSearchTracks.isNotEmpty()) {
            page.addView(sectionTitle("Recent discoveries"))
            lastSearchTracks.take(5).forEach { addTrackRow(page, it) }
        }
        page.addView(results)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(page)
        }
        contentHost.addView(scroll, LinearLayout.LayoutParams(-1, -1))
    }

    private fun renderLibraryTab() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(TextView(this).apply {
            text = "Your Library"; textSize = 27f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.text); setPadding(dp(2), dp(8), 0, dp(10))
        })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(makeButton("+ Create", theme.accent, theme.background) {
            createPlaylistDialog()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        actions.addView(makeButton("Import", theme.surface, theme.text) {
            importPlaylistBackup()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(actions)
        page.addView(imageBanner(
            "https://images.unsplash.com/photo-1506157786151-b8491531f063?auto=format&fit=crop&w=1200&q=85",
            "Liked Songs",
            "Your personal collection · saved on this device",
            116
        ) {
            status.text = "Liked Songs collection is stored locally on this device."
        })
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Playlists", "Albums", "Artists", "Liked Songs", "Languages").forEachIndexed { index, label ->
            filters.addView(TextView(this).apply {
                text = label; textSize = 10f; gravity = Gravity.CENTER
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setTextColor(if (index == 0) theme.background else theme.text)
                background = roundedBackground(if (index == 0) theme.accent else theme.surface, 18)
                setOnClickListener {
                    when (label) {
                        "Albums" -> showAlbums()
                        "Artists" -> showArtists()
                        "Languages" -> showLanguages()
                        "Liked Songs" -> { currentTab = "LIKED"; buildUi() }
                        else -> showPlaylists()
                    }
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6); topMargin = dp(12); bottomMargin = dp(10) })
        }
        page.addView(filters)
        status = TextView(this).apply {
            text = "Saved on this device · " + playlistStore.listPlaylists().size + " playlists"
            textSize = 11f; setTextColor(theme.muted); setPadding(dp(2), 0, 0, dp(8))
        }
        page.addView(status)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val playlists = playlistStore.listPlaylists()
        if (playlists.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Your library is ready. Create a playlist or add a song from Search."
                textSize = 13f; setTextColor(theme.muted); setPadding(dp(3), dp(14), dp(3), dp(14))
            })
        } else {
            playlists.forEachIndexed { index, playlist ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8)); background = glassBackground(theme.surface, 12)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
                    setOnClickListener { showPlaylistDetails(playlist.id) }
                }
                val playlistCover = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = roundedBackground(theme.surface, 9)
                    clipToOutline = true
                }
                val coverUrls = listOf(
                    "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?auto=format&fit=crop&w=300&q=80",
                    "https://images.unsplash.com/photo-1511379938547-c1f69419868d?auto=format&fit=crop&w=300&q=80",
                    "https://images.unsplash.com/photo-1506157786151-b8491531f063?auto=format&fit=crop&w=300&q=80"
                )
                ArtworkLoader.load(playlistCover, coverUrls[index % coverUrls.size])
                row.addView(playlistCover, LinearLayout.LayoutParams(dp(54), dp(54)))
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11), 0, 0, 0) }
                info.addView(TextView(this).apply {
                    text = playlist.name; textSize = 13f; setTypeface(null, Typeface.BOLD)
                    setTextColor(theme.text); maxLines = 1
                })
                info.addView(TextView(this).apply {
                    text = "Playlist · " + playlist.trackCount + " songs"
                    textSize = 10f; setTextColor(theme.muted); setPadding(0, dp(3), 0, 0)
                })
                row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(this).apply { text = "›"; textSize = 24f; setTextColor(theme.muted) })
                list.addView(row)
            }
        }
        page.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        contentHost.addView(page, LinearLayout.LayoutParams(-1, -1))
    }


    private fun openTrackCollection(title: String, subtitle: String, tracks: List<MusicTrack>, artwork: String) {
        detailOriginTab = currentTab
        detailTitle = title; detailSubtitle = subtitle; detailTracks = tracks; detailArtworkUrl = artwork; detailPlaylistId = null
        currentTab = "GROUP_DETAIL"; buildUi()
    }
    private fun addBackButton(page: LinearLayout, destination: String = "LIBRARY", label: String = "‹  BACK") {
        page.addView(makeButton(label, theme.surface, theme.text) {
            currentTab = destination
            buildUi()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private fun renderAlbumsTab() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addBackButton(page)
        page.addView(TextView(this).apply { text = "Albums"; textSize = 27f; setTypeface(null, Typeface.BOLD); setTextColor(theme.text); setPadding(dp(2), dp(8), 0, dp(8)) })
        val albums = lastSearchTracks.filter { it.album.isNotBlank() }.groupBy { it.album.trim() }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
        if (albums.isEmpty()) {
            page.addView(imageBanner("https://images.unsplash.com/photo-1511379938547-c1f69419868d?auto=format&fit=crop&w=1000&q=85", "Albums from your discoveries", "Search music to discover album collections from provider metadata.", 190))
            page.addView(makeButton("FIND MUSIC", theme.accent, theme.background) { currentTab = "SEARCH"; buildUi() })
        } else albums.entries.forEachIndexed { index, entry ->
            val art = listOf("https://images.unsplash.com/photo-1493225457124-a3eb161ffa5f?auto=format&fit=crop&w=600&q=85", "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?auto=format&fit=crop&w=600&q=85", "https://images.unsplash.com/photo-1511379938547-c1f69419868d?auto=format&fit=crop&w=600&q=85")[index % 3]
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = glassBackground(theme.surface, 14); setPadding(dp(9), dp(9), dp(9), dp(9)); layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }; setOnClickListener { openTrackCollection(entry.key, "Album · ${entry.value.size} tracks", entry.value, art) } }
            val cover = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = roundedBackground(theme.surface, 10) }; ArtworkLoader.load(cover, art)
            row.addView(cover, LinearLayout.LayoutParams(dp(76), dp(76)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            info.addView(TextView(this).apply { text = entry.key; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(theme.text); maxLines = 2 })
            info.addView(TextView(this).apply { text = "Album · ${entry.value.size} tracks"; textSize = 11f; setTextColor(theme.muted); setPadding(0, dp(5), 0, 0) })
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(TextView(this).apply { text = "›"; textSize = 25f; setTextColor(theme.muted) }); page.addView(row)
        }
        contentHost.addView(ScrollView(this).apply { addView(page) })
    }
    private fun renderArtistsTab() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addBackButton(page)
        page.addView(TextView(this).apply { text = "Artists"; textSize = 27f; setTypeface(null, Typeface.BOLD); setTextColor(theme.text); setPadding(dp(2), dp(8), 0, dp(8)) })
        val artists = lastSearchTracks.filter { it.creator.isNotBlank() && it.creator != "Unknown creator" }.groupBy { it.creator.trim() }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
        if (artists.isEmpty()) {
            page.addView(imageBanner("https://images.unsplash.com/photo-1516280440614-37939bbacd81?auto=format&fit=crop&w=1000&q=85", "Artists you discover", "Search for a singer or band to build this artist collection.", 190))
            page.addView(makeButton("SEARCH ARTISTS", theme.accent, theme.background) { currentTab = "SEARCH"; buildUi() })
        } else artists.entries.forEachIndexed { index, entry ->
            val art = listOf("https://images.unsplash.com/photo-1516280440614-37939bbacd81?auto=format&fit=crop&w=600&q=85", "https://images.unsplash.com/photo-1506157786151-b8491531f063?auto=format&fit=crop&w=600&q=85", "https://images.unsplash.com/photo-1493225457124-a3eb161ffa5f?auto=format&fit=crop&w=600&q=85")[index % 3]
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = glassBackground(theme.surface, 14); setPadding(dp(9), dp(9), dp(9), dp(9)); layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }; setOnClickListener { openTrackCollection(entry.key, "Artist · ${entry.value.size} tracks", entry.value, art) } }
            val cover = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = roundedBackground(theme.surface, 40) }; ArtworkLoader.load(cover, art)
            row.addView(cover, LinearLayout.LayoutParams(dp(76), dp(76)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            info.addView(TextView(this).apply { text = entry.key; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(theme.text); maxLines = 2 })
            info.addView(TextView(this).apply { text = "${entry.value.size} tracks · Artist"; textSize = 11f; setTextColor(theme.muted); setPadding(0, dp(5), 0, 0) })
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(TextView(this).apply { text = "›"; textSize = 25f; setTextColor(theme.muted) }); page.addView(row)
        }
        contentHost.addView(ScrollView(this).apply { addView(page) })
    }
    private fun renderLanguagesTab() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addBackButton(page)
        page.addView(TextView(this).apply { text = "Languages"; textSize = 27f; setTypeface(null, Typeface.BOLD); setTextColor(theme.text); setPadding(dp(2), dp(8), 0, dp(8)) })
        page.addView(imageBanner("https://images.unsplash.com/photo-1470225620780-dba8ba36b745?auto=format&fit=crop&w=1000&q=85", "Music without borders", "Explore music by language and region.", 170))
        val languages = lastSearchTracks.filter { it.language.isNotBlank() }
            .groupBy { it.language.trim().replaceFirstChar { ch -> ch.uppercase() } }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)
        if (languages.isNotEmpty()) {
            languages.forEach { (name, tracks) ->
                page.addView(makeButton("$name · ${tracks.size} tracks", theme.surface, theme.text) {
                    openTrackCollection(name, "Language · ${tracks.size} tracks", tracks,
                        "https://images.unsplash.com/photo-1511379938547-c1f69419868d?auto=format&fit=crop&w=900&q=85")
                })
            }
        } else {
            val choices = listOf("Tamil", "Hindi", "Malayalam", "Telugu", "Kannada", "English", "Punjabi", "Bengali", "Marathi", "Urdu")
            choices.forEach { language ->
                page.addView(makeButton(language, theme.surface, theme.text) {
                    currentTab = "SEARCH"; buildUi()
                    searchInput.setText(language); searchArchive(language)
                })
            }
        }
        contentHost.addView(ScrollView(this).apply { addView(page) })
    }

    private fun renderLikedSongsTab() {
        val tracks = playlistStore.listLikedTracks(); val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addBackButton(page)
        page.addView(imageBanner("https://images.unsplash.com/photo-1506157786151-b8491531f063?auto=format&fit=crop&w=1200&q=85", "Liked Songs", "${tracks.size} songs · saved privately on this device", 210))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(makeButton("▶ PLAY ALL", theme.accent, theme.background) { if (tracks.isNotEmpty()) { playPlaylist(tracks); openNowPlaying() } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(7) })
        actions.addView(makeButton("SHUFFLE", theme.surface, theme.text) { if (tracks.isNotEmpty()) { playPlaylist(tracks.shuffled()); openNowPlaying() } }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(actions); page.addView(sectionTitle("Your favourites"))
        if (tracks.isEmpty()) page.addView(TextView(this).apply { text = "Songs you like will appear here. Tap the heart beside any track."; textSize = 13f; setTextColor(theme.muted); setPadding(dp(3), dp(12), dp(3), dp(12)) }) else tracks.forEach { addTrackRow(page, it) }
        contentHost.addView(ScrollView(this).apply { addView(page) })
    }
    private fun renderGroupDetailTab() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addBackButton(page, detailOriginTab)
        page.addView(imageBanner(detailArtworkUrl, detailTitle, detailSubtitle, 218))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(makeButton("▶ PLAY ALL", theme.accent, theme.background) { if (detailTracks.isNotEmpty()) { playPlaylist(detailTracks); openNowPlaying() } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(7) })
        actions.addView(makeButton("SHUFFLE", theme.surface, theme.text) { if (detailTracks.isNotEmpty()) { playPlaylist(detailTracks.shuffled()); openNowPlaying() } }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(actions); page.addView(sectionTitle("Track list")); detailTracks.forEach { addTrackRow(page, it) }
        contentHost.addView(ScrollView(this).apply { addView(page) })
    }
    private fun renderPlaylistDetailTab() {
        val id = detailPlaylistId ?: return
        val playlist = playlistStore.listPlaylists().firstOrNull { it.id == id } ?: run { currentTab = "LIBRARY"; buildUi(); return }
        val tracks = playlistStore.getTracks(id); val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addBackButton(page)
        page.addView(imageBanner("https://images.unsplash.com/photo-1470225620780-dba8ba36b745?auto=format&fit=crop&w=1200&q=85", playlist.name, "Playlist · ${tracks.size} songs · stored on this device", 218))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(makeButton("▶ PLAY ALL", theme.accent, theme.background) { if (tracks.isNotEmpty()) { playPlaylist(tracks); openNowPlaying() } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        actions.addView(makeButton("SHUFFLE", theme.surface, theme.text) { if (tracks.isNotEmpty()) { playPlaylist(tracks.shuffled()); openNowPlaying() } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        actions.addView(makeButton("⋮", theme.surface, theme.text) { managePlaylist(id) }, LinearLayout.LayoutParams(dp(48), -2))
        page.addView(actions); page.addView(makeButton("EXPORT PLAYLIST", theme.surface, theme.text) { exportPlaylistBackup(id) }); page.addView(sectionTitle("Track list"))
        if (tracks.isEmpty()) page.addView(TextView(this).apply { text = "This playlist is empty. Add songs from Search."; textSize = 13f; setTextColor(theme.muted); setPadding(dp(3), dp(12), dp(3), dp(12)) }) else tracks.forEach { addTrackRow(page, it) }
        contentHost.addView(ScrollView(this).apply { addView(page) })
    }
    private fun renderProfileTab() {
        val profile = profileStore.profile(); val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addBackButton(page, "SETTINGS")
        page.addView(imageBanner("https://images.unsplash.com/photo-1516280440614-37939bbacd81?auto=format&fit=crop&w=1000&q=85", profile?.username ?: "Your profile", "Your private Solo Music space", 190))
        listOf("Username" to (profile?.username ?: "Listener"), "Storage" to "This device only · no cloud account", "Your library" to "${playlistStore.listPlaylists().size} playlists · ${playlistStore.listLikedTracks().size} liked songs").forEach { (label, value) ->
            page.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glassBackground(theme.surface, 14); setPadding(dp(14), dp(12), dp(14), dp(12)); layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }; addView(TextView(this@MainActivity).apply { text = label; textSize = 10f; setTextColor(theme.muted) }); addView(TextView(this@MainActivity).apply { text = value; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(theme.text); setPadding(0, dp(4), 0, 0) }) })
        }
        page.addView(makeButton("EDIT PROFILE", theme.accent, theme.background) { showProfileDialog() }); page.addView(makeButton("BACK TO HOME", theme.surface, theme.text) { currentTab = "HOME"; buildUi() })
        contentHost.addView(ScrollView(this).apply { addView(page) })
    }

    private fun renderSettingsTab() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(TextView(this).apply {
            text = "Settings"; textSize = 27f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.text); setPadding(dp(2), dp(8), 0, dp(10))
        })
        page.addView(TextView(this).apply {
            text = "Make Solo Music feel like yours."
            textSize = 12f; setTextColor(theme.muted); setPadding(dp(2), 0, 0, dp(12))
        })
        addHomeCard(page, "Appearance", "Theme: " + selectedTheme, "CHANGE THEME") { showThemePicker() }
        addHomeCard(page, "Accent colour", "Personalize highlights and controls.", "CHANGE COLOUR") { showAccentPicker() }
        addHomeCard(page, "Extensions", extensionStore.list().size.toString() + " installed · catalog, themes and lyrics", "MANAGE EXTENSIONS") { showExtensions() }
        addHomeCard(page, "Local profile", profileStore.profile()?.username ?: "Listener", "OPEN PROFILE") { currentTab = "PROFILE"; buildUi() }
        page.addView(TextView(this).apply {
            text = "SOLO MUSIC  ·  FREE  ·  NO ADS"; textSize = 9f
            letterSpacing = 0.1f; gravity = Gravity.CENTER
            setTextColor(theme.muted); setPadding(0, dp(18), 0, dp(14))
        })
        contentHost.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(-1, -1))
    }

    private fun openNowPlaying() {
        if (currentTrack == null && (player?.mediaItemCount ?: 0) == 0) return
        playerOriginTab = currentTab
        currentTab = "PLAYER"
        buildUi()
    }

    private fun renderPlayerTab() {
        val track = currentTrack
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF83C9E8.toInt(), 0xFF1764C8.toInt(), 0xFF071B68.toInt(), 0xFFB6DCEB.toInt()))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(16))
        }
        top.addView(TextView(this).apply {
            text = "⌄"; textSize = 28f; setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(8), 0, dp(18), 0)
            setOnClickListener { currentTab = playerOriginTab; buildUi() }
        })
        top.addView(TextView(this).apply {
            text = "NOW PLAYING"; textSize = 10f; letterSpacing = 0.16f
            setTypeface(null, Typeface.BOLD); setTextColor(0xEEFFFFFF.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(this).apply {
            text = "⋮"; textSize = 23f; setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(10), 0, dp(8), 0)
            setOnClickListener {
                track?.let { selected ->
                    AlertDialog.Builder(this@MainActivity)
                        .setItems(arrayOf("Add to playlist", "View source", "View license", "Lyrics")) { _, which ->
                            when (which) {
                                0 -> addTrackToPlaylist(selected)
                                1 -> openExternalLink("Source", selected.landingUrl)
                                2 -> openExternalLink("License", selected.licenseUrl)
                                3 -> showLyrics(selected)
                            }
                        }.show()
                }
            }
        })
        page.addView(top)

        val glassCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            background = liquidGlassBackground()
            elevation = dp(12).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(2); rightMargin = dp(2)
            }
        }
        val trackHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBackground(0xFF26364D.toInt(), 18)
            clipToOutline = true
            elevation = dp(4).toFloat()
        }
        ArtworkLoader.load(cover,
            "https://images.unsplash.com/photo-1511379938547-c1f69419868d?auto=format&fit=crop&w=900&q=85")
        trackHeader.addView(cover, LinearLayout.LayoutParams(dp(112), dp(112)))
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0)
        }
        details.addView(TextView(this).apply {
            text = track?.title ?: player?.currentMediaItem?.mediaMetadata?.title?.toString() ?: "Nothing playing"
            textSize = 19f; setTypeface(null, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt()); maxLines = 2
        })
        details.addView(TextView(this).apply {
            text = track?.creator ?: player?.currentMediaItem?.mediaMetadata?.artist?.toString() ?: "Choose a track"
            textSize = 14f; setTextColor(0xE8FFFFFF.toInt())
            maxLines = 1; setPadding(0, dp(5), 0, 0)
        })
        trackHeader.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
        glassCard.addView(trackHeader)

        val seek = SeekBar(this).apply {
            max = (player?.duration ?: 0L).coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            progress = (player?.currentPosition ?: 0L).coerceAtLeast(0L).coerceAtMost(max.toLong()).toInt()
            progressTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            thumbTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    seekBar?.let { player?.seekTo(it.progress.toLong()) }
                }
            })
        }
        glassCard.addView(seek, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(18); leftMargin = dp(-5); rightMargin = dp(-5)
        })
        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        times.addView(TextView(this).apply {
            text = formatTime(player?.currentPosition ?: 0L)
            textSize = 11f; setTextColor(0xF5FFFFFF.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(TextView(this).apply {
            text = if ((player?.duration ?: 0L) > 0L) "-" + formatTime((player?.duration ?: 0L) - (player?.currentPosition ?: 0L)) else "--:--"
            textSize = 11f; setTextColor(0xF5FFFFFF.toInt()); gravity = Gravity.END
        })
        glassCard.addView(times)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(2))
        }
        fun glassControl(label: String, size: Float, active: Boolean = false, action: () -> Unit): TextView =
            TextView(this).apply {
                text = label; textSize = size; gravity = Gravity.CENTER
                setTextColor(if (active) 0xFFFFFFFF.toInt() else 0xF2FFFFFF.toInt())
                setPadding(dp(9), dp(9), dp(9), dp(9))
                if (label == "Ⅱ" || label == "▶") {
                    background = GradientDrawable().apply {
                        setColor(0xDDF7FBFF.toInt()); cornerRadius = dp(30).toFloat()
                        setStroke(dp(1), 0xCCFFFFFF.toInt())
                    }
                    setTextColor(0xFF124B9A.toInt())
                    setPadding(dp(17), dp(10), dp(17), dp(10))
                    elevation = dp(5).toFloat()
                } else if (active) {
                    background = GradientDrawable().apply {
                        setColor(0x337FFFFF); cornerRadius = dp(22).toFloat()
                    }
                }
                setOnClickListener { action() }
            }
        controls.addView(glassControl("⇄", 19f, shuffleEnabled) {
            shuffleEnabled = !shuffleEnabled; player?.shuffleModeEnabled = shuffleEnabled; openNowPlaying()
        })
        controls.addView(glassControl("◀|", 22f) { player?.seekToPreviousMediaItem() })
        controls.addView(glassControl(if (player?.isPlaying == true) "Ⅱ" else "▶", 25f) {
            player?.let { p -> if (p.isPlaying) p.pause() else p.play() }; openNowPlaying()
        })
        controls.addView(glassControl("|▶", 22f) { player?.seekToNextMediaItem() })
        controls.addView(glassControl(if (repeatMode == Player.REPEAT_MODE_ONE) "↻1" else "↻", 19f,
            repeatMode != Player.REPEAT_MODE_OFF) {
            repeatMode = when (repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            player?.repeatMode = repeatMode; openNowPlaying()
        })
        glassCard.addView(controls)
        page.addView(glassCard)

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, 0) }
        bottom.addView(makeButton(if (track != null && playlistStore.isLiked(track.id)) "♥ LIKED" else "♡ LIKE", 0x553A8BE8, 0xFFFFFFFF.toInt()) {
            track?.let { val liked = playlistStore.toggleLikedTrack(it); Toast.makeText(this@MainActivity, if (liked) "Added to Liked Songs" else "Removed from Liked Songs", Toast.LENGTH_SHORT).show(); openNowPlaying() }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        bottom.addView(makeButton("UP NEXT", 0x553A8BE8, 0xFFFFFFFF.toInt()) { showQueueDialog() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        bottom.addView(makeButton("+ PLAYLIST", 0x553A8BE8, 0xFFFFFFFF.toInt()) { track?.let { addTrackToPlaylist(it) } }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(bottom)
        contentHost.addView(page, LinearLayout.LayoutParams(-1, -1))
    }

    private fun navigationGlassBackground(): android.graphics.drawable.Drawable {
        fun alpha(color: Int, amount: Int) = android.graphics.Color.argb(
            amount, android.graphics.Color.red(color),
            android.graphics.Color.green(color), android.graphics.Color.blue(color)
        )
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            alpha(0xFF17202F.toInt(), 238),
            alpha(theme.surface, 224),
            alpha(0xFF263B58.toInt(), 230)
        )).apply {
            cornerRadius = dp(27).toFloat()
            setStroke(dp(1), 0x99FFFFFF.toInt())
        }
        val topSheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x44FFFFFF, 0x12FFFFFF, 0x00FFFFFF)).apply {
            cornerRadius = dp(27).toFloat()
        }
        val innerEdge = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setStroke(dp(1), 0x2279CFFF)
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(base, topSheen, innerEdge))
    }

    private fun navigationSelectedGlassBackground(): android.graphics.drawable.Drawable {
        val selected = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xDDA6E8FF.toInt(), 0xD95B9FE8.toInt(), 0xD92C63B8.toInt())).apply {
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), 0xEEFFFFFF.toInt())
        }
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x77FFFFFF, 0x20FFFFFF, 0x00FFFFFF)).apply {
            cornerRadius = dp(20).toFloat()
        }
        val bottomGlow = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(0x0037B9FF, 0x3337B9FF)).apply {
            cornerRadius = dp(20).toFloat()
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(selected, bottomGlow, sheen))
    }

    private fun liquidGlassBackground(): android.graphics.drawable.Drawable {
        fun alpha(color: Int, amount: Int): Int = android.graphics.Color.argb(
            amount, android.graphics.Color.red(color),
            android.graphics.Color.green(color), android.graphics.Color.blue(color)
        )
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(alpha(0xFFBCEBFF.toInt(), 172), alpha(0xFF1768D5.toInt(), 190),
                alpha(0xFF073A9B.toInt(), 205), alpha(0xFF6CCBFF.toInt(), 150))).apply {
            cornerRadius = dp(30).toFloat(); setStroke(dp(1), 0xBFFFFFFF.toInt())
        }
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x66FFFFFF, 0x18FFFFFF, 0x0877BFFF)).apply {
            cornerRadius = dp(30).toFloat(); setStroke(dp(1), 0x44FFFFFF)
        }
        val glow = GradientDrawable().apply {
            setColor(android.graphics.Color.TRANSPARENT); cornerRadius = dp(30).toFloat()
            setStroke(dp(2), 0x337FEAFF)
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(base, sheen, glow))
    }

    private fun formatTime(milliseconds: Long): String {
        val seconds = (milliseconds.coerceAtLeast(0L) / 1000L).toInt()
        return (seconds / 60).toString() + ":" + (seconds % 60).toString().padStart(2, '0')
    }

    private fun showQueueDialog() {
        val active = player
        if (active == null || active.mediaItemCount == 0) {
            Toast.makeText(this, "Queue is empty.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = (0 until active.mediaItemCount).map { index ->
            val item = active.getMediaItemAt(index)
            val title = item.mediaMetadata.title?.toString().orEmpty().ifBlank { "Unknown track" }
            val artist = item.mediaMetadata.artist?.toString().orEmpty()
            (if (index == active.currentMediaItemIndex) "NOW · " else "") + title +
                if (artist.isBlank()) "" else " — " + artist
        }
        AlertDialog.Builder(this).setTitle("Up next · " + active.mediaItemCount + " tracks")
            .setItems(labels.toTypedArray()) { _, index -> active.seekToDefaultPosition(index); active.play() }
            .setNegativeButton("CLOSE", null).show()
    }

    private fun addTrackRow(parent: LinearLayout, track: MusicTrack) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8)); background = glassBackground(theme.surface, 12)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
        }
        val artwork = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBackground(theme.surface, 9)
            clipToOutline = true
        }
        ArtworkLoader.load(artwork,
            "https://images.unsplash.com/photo-1493225457124-a3eb161ffa5f?auto=format&fit=crop&w=240&q=80")
        row.addView(artwork, LinearLayout.LayoutParams(dp(48), dp(48)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(5), 0) }
        info.addView(TextView(this).apply {
            text = track.title; textSize = 12f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.text); maxLines = 1
        })
        info.addView(TextView(this).apply {
            text = track.creator + " · " + track.source; textSize = 10f; setTextColor(theme.muted); maxLines = 1
        })
        info.addView(TextView(this).apply {
            text = track.license; textSize = 9f; setTextColor(theme.muted); maxLines = 1
        })
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(this).apply {
            text = if (playlistStore.isLiked(track.id)) "♥" else "♡"; textSize = 19f
            setTextColor(if (playlistStore.isLiked(track.id)) theme.accent else theme.muted); setPadding(dp(6), dp(6), dp(6), dp(6))
            setOnClickListener { val liked = playlistStore.toggleLikedTrack(track); text = if (liked) "♥" else "♡"; setTextColor(if (liked) theme.accent else theme.muted) }
        })
        row.addView(TextView(this).apply {
            text = "▶"; textSize = 19f; setTextColor(theme.accent); setPadding(dp(7), dp(6), dp(5), dp(6))
            setOnClickListener { playTrack(track); openNowPlaying() }
        })
        row.addView(TextView(this).apply {
            text = "+"; textSize = 22f; setTextColor(theme.muted); setPadding(dp(8), dp(5), dp(5), dp(5))
            setOnClickListener { addTrackToPlaylist(track) }
        })
        parent.addView(row)
    }

    private fun showOnboardingScreen() {
        val t = theme
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(34), dp(28), dp(28))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF11131B.toInt(), 0xFF202033.toInt(), 0xFF11131B.toInt()))
        }
        page.addView(TextView(this).apply {
            text = "SOLO MUSIC"; textSize = 29f; letterSpacing = 0.12f
            setTypeface(null, Typeface.BOLD); setTextColor(0xFFFFFFFF.toInt()); setPadding(0, dp(26), 0, dp(8))
        })
        page.addView(TextView(this).apply {
            text = "Your music space starts here."; textSize = 15f
            setTextColor(0xFFD5D3DF.toInt()); setPadding(0, 0, 0, dp(18))
        })
        page.addView(imageBanner(
            "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?auto=format&fit=crop&w=1200&q=85",
            "A world of music, made personal.",
            "Create your local Solo profile and start exploring.",
            176
        ))
        val avatar = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92)).apply { bottomMargin = dp(12) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(android.R.drawable.ic_menu_myplaces)
            imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF303044.toInt()); setStroke(dp(2), t.accent) }
            clipToOutline = true
        }
        profilePreview = avatar
        page.addView(avatar)
        page.addView(makeButton("ADD PROFILE PHOTO", 0xFF303044.toInt(), 0xFFFFFFFF.toInt()) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(intent, REQUEST_PROFILE_PHOTO)
        })
        val username = EditText(this).apply {
            hint = "Choose a username"; setSingleLine(true); setTextColor(-1)
            setHintTextColor(0xFFB8B5C6.toInt()); backgroundTintList = ColorStateList.valueOf(t.accent)
        }
        val password = EditText(this).apply {
            hint = "Create account password (minimum 6 characters)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(-1); setHintTextColor(0xFFB8B5C6.toInt()); backgroundTintList = ColorStateList.valueOf(t.accent)
        }
        val confirm = EditText(this).apply {
            hint = "Confirm password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(-1); setHintTextColor(0xFFB8B5C6.toInt()); backgroundTintList = ColorStateList.valueOf(t.accent)
        }
        page.addView(username, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
        page.addView(password, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        page.addView(confirm, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        page.addView(TextView(this).apply {
            text = "LOCAL PROFILE · NO ONLINE ACCOUNT · NO ADS"; textSize = 10f
            gravity = Gravity.CENTER; setTextColor(0xFFB8B5C6.toInt()); setPadding(0, dp(22), 0, dp(18))
        })
        page.addView(makeButton("CREATE PROFILE", t.accent, 0xFF11131B.toInt()) {
            val secret = password.text.toString().toCharArray()
            val confirmation = confirm.text.toString().toCharArray()
            runCatching {
                require(secret.isNotEmpty()) { "Create a password to finish account registration." }
                require(secret.contentEquals(confirmation)) { "Passwords do not match." }
                profileStore.save(username.text.toString(), pendingAvatarUri, secret)
            }.onSuccess {
                secret.fill('\u0000'); confirmation.fill('\u0000'); profilePreview = null
                currentTab = "HOME"; buildUi()
            }.onFailure {
                secret.fill('\u0000'); confirmation.fill('\u0000')
                Toast.makeText(this, it.message ?: "Could not create profile.", Toast.LENGTH_LONG).show()
            }
        }, LinearLayout.LayoutParams(-1, dp(50)))
        setContentView(ScrollView(this).apply { addView(page) })
    }

    private fun showLocalUnlockScreen() {
        val t = theme
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(30), dp(30), dp(30), dp(30)); setBackgroundColor(t.background)
        }
        page.addView(TextView(this).apply {
            text = "SOLO MUSIC"; textSize = 28f; letterSpacing = 0.1f
            setTypeface(null, Typeface.BOLD); setTextColor(t.text)
        })
        page.addView(TextView(this).apply {
            text = "Welcome back, " + (profileStore.profile()?.username ?: "Listener")
            textSize = 18f; setTextColor(t.text); setPadding(0, dp(16), 0, dp(20))
        })
        val input = EditText(this).apply {
            hint = "Local password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(t.text); setHintTextColor(t.muted)
        }
        page.addView(input, LinearLayout.LayoutParams(-1, -2))
        page.addView(makeButton("UNLOCK SOLO MUSIC", t.accent, t.background) {
            if (profileStore.verifyPassword(input.text.toString().toCharArray())) {
                currentTab = "HOME"; buildUi()
            } else input.error = "Incorrect password"
        }, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(18) })
        setContentView(page)
    }

    private fun showLocalUnlock() {
        val input = EditText(this).apply {
            hint = "Local password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Welcome back, ${profileStore.profile()?.username ?: "listener"}")
            .setMessage("This profile is stored only on this device.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("UNLOCK", null)
            .setNegativeButton("EXIT") { _, _ -> finish() }
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val ok = profileStore.verifyPassword(input.text.toString().toCharArray())
                        if (ok) dialog.dismiss()
                        else input.error = "Incorrect password"
                    }
                }
                dialog.show()
            }
    }

    private fun showProfileDialog() {
        val existing = profileStore.profile()
        if (pendingAvatarUri.isBlank()) pendingAvatarUri = existing?.avatarUri.orEmpty()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
        }
        val username = EditText(this).apply {
            hint = "Username (3–24 characters)"
            setSingleLine(true)
            setText(existing?.username.orEmpty())
        }
        val password = EditText(this).apply {
            hint = if (existing?.hasPassword == true) "New local password (blank = keep current)" else "Local password (optional, min 6)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val confirmPassword = EditText(this).apply {
            hint = "Confirm local password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val preview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                (88 * resources.displayMetrics.density).toInt(),
                (88 * resources.displayMetrics.density).toInt()
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (pendingAvatarUri.isNotBlank()) setImageURI(Uri.parse(pendingAvatarUri))
            else setImageResource(android.R.drawable.sym_def_app_icon)
        }
        profilePreview = preview
        val photo = makeButton("CHOOSE PROFILE PHOTO", theme.surface, theme.text) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(intent, REQUEST_PROFILE_PHOTO)
        }
        panel.addView(preview)
        panel.addView(photo)
        panel.addView(username)
        panel.addView(password)
        panel.addView(confirmPassword)
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Create your local profile" else "Edit local profile")
            .setMessage("Your profile and password stay on this phone. No online account or cloud sync.")
            .setView(panel)
            .setPositiveButton("SAVE") { _, _ ->
                val secret = password.text.toString().toCharArray()
                val confirmation = confirmPassword.text.toString().toCharArray()
                runCatching {
                    require(secret.isEmpty() || secret.contentEquals(confirmation)) { "Passwords do not match." }
                    profileStore.save(username.text.toString(), pendingAvatarUri,
                        if (secret.isEmpty()) null else secret)
                }.onSuccess {
                    status.text = "Local profile saved."
                    buildUi()
                }.onFailure { status.text = it.message ?: "Could not save profile." }
                    secret.fill('\u0000')
                confirmation.fill('\u0000')
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun showExtensions() {
        val installed = extensionStore.list()
        val labels = installed.map {
            "${it.name} · ${it.version} · ${if (it.enabled) "ON" else "OFF"}" +
                if (it.type in setOf("catalog", "lyrics")) " · NET ${if (it.networkApproved) "OK" else "OFF"}" else ""
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle("Solo Extensions")
            .setItems(labels) { _, index ->
                val extension = installed[index]
                val actions = mutableListOf(if (extension.enabled) "Disable" else "Enable")
                val networkAction = if (extension.type in setOf("catalog", "lyrics")) actions.size.also {
                    actions += if (extension.networkApproved) "Revoke network access" else "Approve network access"
                } else -1
                val removeAction = actions.size.also { actions += "Remove" }
                val detailsAction = actions.size.also { actions += "Details" }
                AlertDialog.Builder(this).setTitle(extension.name).setItems(actions.toTypedArray()) { _, action ->
                    when (action) {
                        0 -> runCatching { extensionStore.setEnabled(extension.id, !extension.enabled) }
                            .onSuccess { status.text = "Extension setting updated." }
                            .onFailure { status.text = it.message ?: "Update failed." }
                        networkAction -> AlertDialog.Builder(this)
                            .setTitle(if (extension.networkApproved) "Revoke network access?" else "Allow network access?")
                            .setMessage("This extension can send your search text to its configured HTTPS provider. Only approve extensions from sources you trust.")
                            .setPositiveButton(if (extension.networkApproved) "REVOKE" else "ALLOW") { _, _ ->
                                runCatching { extensionStore.setNetworkApproved(extension.id, !extension.networkApproved) }
                                    .onSuccess { status.text = "Network permission updated." }
                                    .onFailure { status.text = it.message ?: "Permission update failed." }
                            }.setNegativeButton("CANCEL", null).show()
                        removeAction -> AlertDialog.Builder(this).setTitle("Remove extension?")
                            .setMessage("Remove ${extension.name} from this device?")
                            .setPositiveButton("REMOVE") { _, _ ->
                                extensionStore.remove(extension.id)
                                status.text = "Extension removed."
                            }.setNegativeButton("CANCEL", null).show()
                        detailsAction -> AlertDialog.Builder(this).setTitle(extension.name)
                            .setMessage("${extension.description}\n\nType: ${extension.type}\nVersion: ${extension.version}\nLicense: ${extension.license}\nNetwork permission: ${if (extension.networkApproved) "approved" else "not approved"}\n\nDownloaded code is never executed.")
                            .setPositiveButton("CLOSE", null).show()
                    }
                }.setNegativeButton("CANCEL", null).show()
            }
            .setPositiveButton("IMPORT FILE", null)
            .setNeutralButton("CREATE JSON", null)
            .setNegativeButton("CLOSE", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                }
                startActivityForResult(intent, REQUEST_EXTENSION_IMPORT)
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                AlertDialog.Builder(this)
                    .setTitle("Choose extension type")
                    .setItems(arrayOf("Music catalog", "Theme pack", "Licensed lyrics")) { _, type ->
                        showCreateExtensionEditor(type)
                    }
                    .setNegativeButton("CANCEL", null)
                    .show()
            }
        }
        if (installed.isEmpty()) {
            dialog.setMessage("No extensions installed yet. Import a Solo extension JSON manifest.")
        }
        dialog.show()
    }


    private fun showCreateExtensionEditor(typeIndex: Int) {
        val type = when (typeIndex) {
            0 -> "catalog"
            1 -> "theme"
            else -> "lyrics"
        }
        val template = when (type) {
            "catalog" -> """{
  "manifestVersion": 1,
  "id": "my.custom.catalog",
  "name": "My Music Catalog",
  "version": "1.0.0",
  "type": "catalog",
  "description": "My permitted open-license music API.",
  "license": "MIT",
  "permissions": ["network_provider"],
  "catalog": {
    "endpoint": "https://catalog.example.org/api/search",
    "queryParam": "q",
    "resultsKey": "results",
    "fields": {
      "id": "id",
      "title": "title",
      "creator": "artist",
      "audioUrl": "audio_url",
      "license": "license",
      "licenseUrl": "license_url",
      "landingUrl": "page_url",
      "album": "album",
      "language": "language",
      "searchAliases": "aliases",
      "tags": "tags"
    }
  }
}"""
            "lyrics" -> """{
  "manifestVersion": 1,
  "id": "my.custom.openlyrics",
  "name": "My Licensed Lyrics",
  "version": "1.0.0",
  "type": "lyrics",
  "description": "Lyrics provider with explicit reuse licensing.",
  "license": "MIT",
  "permissions": ["network_provider"],
  "lyrics": {
    "endpoint": "https://lyrics.example.org/api/search",
    "queryParam": "q",
    "fields": {
      "lyrics": "lyrics",
      "license": "license",
      "licenseUrl": "license_url"
    }
  }
}"""
            else -> """{
  "manifestVersion": 1,
  "id": "my.custom.theme",
  "name": "My Theme",
  "version": "1.0.0",
  "type": "theme",
  "description": "A custom Solo Music theme.",
  "license": "CC0-1.0",
  "permissions": [],
  "theme": {
    "background": "#101018",
    "surface": "#1C1B27",
    "text": "#FFFFFF",
    "muted": "#B8B2C7",
    "accent": "#B78CFF"
  }
}"""
        }
        val input = EditText(this).apply {
            setText(template)
            setTextColor(theme.text)
            setHintTextColor(theme.muted)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 10
            maxLines = 16
            gravity = Gravity.TOP
            setPadding(16, 12, 16, 12)
            typeface = Typeface.MONOSPACE
        }
        val scroll = ScrollView(this).apply { addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Create $type extension")
            .setMessage("Edit the JSON manifest. Replace example.org with an API you are authorized to use. Network access stays blocked until you approve it.")
            .setView(scroll)
            .setPositiveButton("INSTALL") { _, _ ->
                runCatching { extensionStore.installManifest(input.text.toString()) }
                    .onSuccess { status.text = "Created ${it.name}. Review its permissions in EXTENSIONS." }
                    .onFailure { status.text = it.message ?: "Invalid extension manifest." }
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun shuffleLabel(): String = if (shuffleEnabled) "SHUFFLE: ON" else "SHUFFLE: OFF"

    private fun repeatLabel(): String = when (repeatMode) {
        Player.REPEAT_MODE_ALL -> "REPEAT: ALL"
        Player.REPEAT_MODE_ONE -> "REPEAT: ONE"
        else -> "REPEAT: OFF"
    }

    private fun makeButton(label: String, background: Int, foreground: Int, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 10f
            isAllCaps = false
            minHeight = (38 * resources.displayMetrics.density).toInt()
            setPadding(8, 0, 8, 0)
            setTextColor(foreground)
            backgroundTintList = ColorStateList.valueOf(background)
            stateListAnimator = null
            elevation = 0f
            setOnClickListener { action() }
        }
    }


    private fun glassBackground(tintColor: Int, radiusDp: Int): android.graphics.drawable.Drawable {
        fun alpha(color: Int, value: Int): Int =
            android.graphics.Color.argb(value, android.graphics.Color.red(color),
                android.graphics.Color.green(color), android.graphics.Color.blue(color))
        val fill = GradientDrawable().apply {
            setColor(alpha(tintColor, 218))
            cornerRadius = dp(radiusDp).toFloat()
        }
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(alpha(0xFFFFFFFF.toInt(), 38), alpha(0xFFFFFFFF.toInt(), 5))).apply {
            cornerRadius = dp(radiusDp).toFloat()
        }
        val edge = GradientDrawable().apply {
            setColor(android.graphics.Color.TRANSPARENT)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), alpha(0xFFFFFFFF.toInt(), 66))
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(fill, sheen, edge))
    }

    private fun roundedBackground(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * resources.displayMetrics.density
        }

    private fun refreshPlaybackLabels() {
        if (!::shuffleButton.isInitialized || !::repeatButton.isInitialized) return
        shuffleButton.text = shuffleLabel()
        repeatButton.text = repeatLabel()
        shuffleButton.setTextColor(if (shuffleEnabled) theme.accent else theme.text)
        repeatButton.setTextColor(if (repeatMode != Player.REPEAT_MODE_OFF) theme.accent else theme.text)
    }

    private fun refreshNowPlaying() {
        if (!::nowPlayingTitle.isInitialized || !::nowPlayingArtist.isInitialized) return
        val track = currentTrack
        nowPlayingTitle.text = track?.title ?: "NOTHING PLAYING"
        nowPlayingArtist.text = track?.let { it.creator + " · " + it.source } ?: "Choose a track to start listening"
    }



    private fun showLibraryBrowser() {
        AlertDialog.Builder(this)
            .setTitle("Browse your music")
            .setItems(arrayOf("Albums", "Artists", "Languages")) { _, which ->
                when (which) {
                    0 -> showAlbums()
                    1 -> showArtists()
                    2 -> showLanguages()
                }
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun showArtists() { currentTab = "ARTISTS"; buildUi() }
    private fun showLanguages() { currentTab = "LANGUAGES"; buildUi() }

    private fun showTrackGroup(title: String, tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(tracks.map { "${it.title} — ${it.creator}" }.toTypedArray()) { _, index ->
                playTrack(tracks[index])
            }
            .setPositiveButton("PLAY ALL") { _, _ -> playPlaylist(tracks) }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun showAlbums() { currentTab = "ALBUMS"; buildUi() }
    private fun showThemePicker() {
        val packs = extensionStore.themePacks()
        val names = themes.map { it.name } + packs.map { it.name + " · Extension" }
        val keys = themes.map { it.name } + packs.map { "extension:" + it.id }
        AlertDialog.Builder(this)
            .setTitle("Choose your Solo theme")
            .setItems(names.toTypedArray()) { dialog, which ->
                selectedTheme = keys[which]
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
            catch (e: Exception) {
                if (::status.isInitialized) status.text = "Player unavailable: ${e.message}"
                else Toast.makeText(this, "Player unavailable.", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun searchArchive(rawQuery: String) {
        val query = rawQuery.trim()
            .replace(Regex("^(play|search|find|listen to)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .take(120)
        if (query.isBlank()) {
            status.text = "Type a song, artist or album name first."
            return
        }
        activeSearchJob?.cancel()
        results.removeAllViews()
        status.text = "Searching Openverse, Internet Archive and Wikimedia…"
        activeSearchJob = scope.launch {
            try {
                val (tracks, errors) = catalog.search(query, extensionStore.enabledCatalogs())
                if (!isActive) return@launch
                lastSearchTracks = tracks
                status.text = if (tracks.isNotEmpty()) {
                    "Found " + tracks.size + " verified tracks for “" + query + "”."
                } else if (errors.isNotEmpty()) {
                    "No matches yet. Sources reported: " + errors.joinToString(" · ")
                } else {
                    "No verified open-license matches for “" + query + "”. Try a shorter title or artist name."
                }
                tracks.forEach { addTrackRow(results, it) }
                if (errors.isNotEmpty() && tracks.isNotEmpty()) {
                    status.text = status.text.toString() + "\nSome catalogs unavailable: " +
                        errors.joinToString(" · ")
                }
                if (tracks.isEmpty()) {
                    results.addView(TextView(this@MainActivity).apply {
                        text = "Try a shorter title, artist name or language. Only playable tracks with supported reuse licenses are shown."
                        textSize = 12f
                        setTextColor(theme.muted)
                        setPadding(dp(12), dp(16), dp(12), dp(16))
                        background = glassBackground(theme.surface, 15)
                    })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive) status.text = "Search failed: " + (e.message ?: "Please try again.")
            }
        }
    }


    private fun openYouTubeSearch(rawQuery: String) {
        val query = rawQuery.trim()
            .replace(Regex("^(play|search|find|listen to)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .take(120)
        if (query.isBlank()) {
            searchInput.error = "Enter a song, artist or album first."
            return
        }
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val musicUrl = "https://music.youtube.com/search?q=$encoded"
        val youtubeUrl = "https://www.youtube.com/results?search_query=$encoded"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(musicUrl)))
        } catch (_: android.content.ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(youtubeUrl)))
            } catch (_: Exception) {
                Toast.makeText(this, "No browser or YouTube app is available.", Toast.LENGTH_LONG).show()
            }
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(youtubeUrl)))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open YouTube Music.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showLyrics(track: MusicTrack) {
        val providers = extensionStore.enabledLyricsProviders()
        if (providers.isEmpty()) {
            status.text = "No approved lyrics provider installed."
            return
        }
        status.text = "Checking licensed lyrics providers..."
        scope.launch {
            var found: ExtensionLyrics? = null
            val errors = mutableListOf<String>()
            for (provider in providers) {
                val result = withContext(Dispatchers.IO) {
                    runCatching { extensionRuntime.fetchLicensedLyrics(provider, track) }
                }
                result.onSuccess { found = it; return@onSuccess }
                    .onFailure { errors += "${provider.name}: ${it.message ?: "unavailable"}" }
                if (found != null) break
            }
            val lyrics = found
            if (lyrics == null) {
                status.text = "No licensed lyrics available. " + errors.joinToString(" · ")
            } else {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Lyrics · ${track.title}")
                    .setMessage("${lyrics.text}\n\nProvider: ${lyrics.provider}\nLicense: ${lyrics.license}")
                    .setPositiveButton("LICENSE") { _, _ -> openExternalLink("Lyrics license", lyrics.licenseUrl) }
                    .setNegativeButton("CLOSE", null)
                    .show()
                status.text = "Licensed lyrics loaded from ${lyrics.provider}."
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

    private fun mediaItem(track: MusicTrack): MediaItem =
        MediaItem.Builder().setUri(track.audioUrl).setMediaId(track.id)
            .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder()
                .setTitle(track.title).setArtist(track.creator).setAlbumTitle(track.album.ifBlank { track.source }).build())
            .build()

    private fun playTrack(track: MusicTrack) {
        val activePlayer = player
        if (activePlayer == null) { status.text = "Player is still starting. Try again in a moment."; return }
        // A standalone search result leaves playlist queue mode.
        shuffleEnabled = false
        repeatMode = Player.REPEAT_MODE_OFF
        activePlayer.shuffleModeEnabled = false
        activePlayer.repeatMode = Player.REPEAT_MODE_OFF
        activePlayer.setMediaItem(mediaItem(track))
        activePlayer.prepare()
        activePlayer.play()
        currentTrack = track
        refreshNowPlaying()
        refreshPlaybackLabels()
        status.text = "Now playing · ${track.title}"
    }

    private fun playPlaylist(tracks: List<MusicTrack>, startIndex: Int = 0) {
        val activePlayer = player
        if (activePlayer == null) { status.text = "Player is still starting. Try again in a moment."; return }
        if (tracks.isEmpty()) { status.text = "This playlist is empty."; return }
        val safeStartIndex = startIndex.coerceIn(0, tracks.lastIndex)
        activePlayer.setMediaItems(tracks.map(::mediaItem), safeStartIndex, 0L)
        activePlayer.shuffleModeEnabled = shuffleEnabled
        activePlayer.repeatMode = repeatMode
        activePlayer.prepare()
        activePlayer.play()
        currentTrack = tracks[safeStartIndex]
        refreshNowPlaying()
        status.text = "Playing playlist · ${tracks.size} songs"
    }

    private fun addTrackToPlaylist(track: MusicTrack) {
        val playlists = playlistStore.listPlaylists()
        if (playlists.isEmpty()) { createPlaylistDialog(track); return }
        AlertDialog.Builder(this).setTitle("Add to playlist")
            .setItems(playlists.map { "${it.name} (${it.trackCount})" }.toTypedArray()) { _, which ->
                runCatching { playlistStore.addTrack(playlists[which].id, track) }
                    .onSuccess { status.text = "Added to ${playlists[which].name}" }
                    .onFailure { status.text = it.message ?: "Could not add track." }
            }
            .setPositiveButton("NEW PLAYLIST") { _, _ -> createPlaylistDialog(track) }
            .setNegativeButton("CANCEL", null).show()
    }

    private fun createPlaylistDialog(trackToAdd: MusicTrack? = null) {
        val input = EditText(this).apply { hint = "Playlist name"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Create playlist").setView(input)
            .setPositiveButton("CREATE") { _, _ ->
                runCatching {
                    val id = playlistStore.createPlaylist(input.text.toString())
                    trackToAdd?.let { playlistStore.addTrack(id, it) }
                    status.text = if (trackToAdd == null) "Playlist created." else "Playlist created and song added."
                }.onFailure { status.text = it.message ?: "Could not create playlist." }
            }.setNegativeButton("CANCEL", null).show()
    }

    private fun showPlaylists() {
        currentTab = "LIBRARY"
        buildUi()
    }
    private fun showPlaylistDetails(playlistId: Long) { detailPlaylistId = playlistId; currentTab = "PLAYLIST_DETAIL"; buildUi() }
    private fun managePlaylist(playlistId: Long) {
        val playlist = playlistStore.listPlaylists().firstOrNull { it.id == playlistId } ?: return
        val actions = arrayOf("Rename playlist", "Remove songs", "Delete playlist")
        AlertDialog.Builder(this).setTitle(playlist.name).setItems(actions) { _, which ->
            when (which) {
                0 -> {
                    val input = EditText(this).apply { setText(playlist.name); setSingleLine(true) }
                    AlertDialog.Builder(this).setTitle("Rename playlist").setView(input)
                        .setPositiveButton("SAVE") { _, _ ->
                            runCatching { playlistStore.renamePlaylist(playlistId, input.text.toString()) }
                                .onSuccess { status.text = "Playlist renamed." }
                                .onFailure { status.text = it.message ?: "Rename failed." }
                        }.setNegativeButton("CANCEL", null).show()
                }
                1 -> removeSongFromPlaylist(playlistId)
                2 -> AlertDialog.Builder(this).setTitle("Delete playlist?")
                    .setMessage("This removes the playlist and its saved song entries from this app.")
                    .setPositiveButton("DELETE") { _, _ ->
                        playlistStore.deletePlaylist(playlistId); status.text = "Playlist deleted."
                    }.setNegativeButton("CANCEL", null).show()
            }
        }.setNegativeButton("CLOSE", null).show()
    }

    private fun removeSongFromPlaylist(playlistId: Long) {
        val tracks = playlistStore.getTracks(playlistId)
        if (tracks.isEmpty()) { status.text = "This playlist is empty."; return }
        AlertDialog.Builder(this).setTitle("Select a song to remove")
            .setItems(tracks.map { it.title }.toTypedArray()) { _, which ->
                val track = tracks[which]
                AlertDialog.Builder(this).setTitle("Remove song?").setMessage(track.title)
                    .setPositiveButton("REMOVE") { _, _ ->
                        playlistStore.removeTrack(playlistId, track.id); status.text = "Song removed from playlist."
                    }.setNegativeButton("CANCEL", null).show()
            }.setNegativeButton("CANCEL", null).show()
    }

    private fun exportPlaylistBackup(playlistId: Long) {
        pendingExportJson = runCatching { playlistStore.exportPlaylist(playlistId) }.getOrElse {
            status.text = it.message ?: "Could not prepare playlist backup."; return
        }
        val name = playlistStore.listPlaylists().firstOrNull { it.id == playlistId }?.name ?: "playlist"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "${name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.solo-playlist.json")
        }
        startActivityForResult(intent, REQUEST_EXPORT_PLAYLIST)
    }

    private fun importPlaylistBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
        }
        startActivityForResult(intent, REQUEST_IMPORT_PLAYLIST)
    }

    @Deprecated("Use Activity Result APIs in a future UI refactor")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        when (requestCode) {
            REQUEST_EXPORT_PLAYLIST -> {
                val json = pendingExportJson ?: return
                runCatching {
                    contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
                        ?: error("Could not open destination file.")
                }.onSuccess { status.text = "Playlist backup exported." }
                    .onFailure { status.text = it.message ?: "Export failed." }
                pendingExportJson = null
            }
            REQUEST_PROFILE_PHOTO -> {
                runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                pendingAvatarUri = uri.toString()
                runCatching { profilePreview?.setImageURI(uri) }
                if (::status.isInitialized) status.text = "Profile photo selected. Save your profile to apply it."
                else Toast.makeText(this, "Profile photo selected.", Toast.LENGTH_SHORT).show()
            }
            REQUEST_EXTENSION_IMPORT -> runCatching {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Could not read extension manifest.")
                extensionStore.installManifest(json)
            }.onSuccess { extension ->
                status.text = if (extension.type in setOf("catalog", "lyrics")) {
                    "Installed ${extension.name}. Open EXTENSIONS and approve its network permission to use it."
                } else if (extension.type == "theme") {
                    "Installed ${extension.name}. Open THEME to apply it."
                } else "Installed ${extension.name}."
            }.onFailure { status.text = it.message ?: "Extension import failed." }
            REQUEST_IMPORT_PLAYLIST -> runCatching {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Could not read selected file.")
                playlistStore.importPlaylists(json)
            }.onSuccess { count -> status.text = "Imported $count playlist(s)." }
                .onFailure { status.text = it.message ?: "Import failed." }
        }
    }

    companion object {
        private const val REQUEST_EXPORT_PLAYLIST = 4101
        private const val REQUEST_IMPORT_PLAYLIST = 4102
        private const val REQUEST_PROFILE_PHOTO = 4103
        private const val REQUEST_EXTENSION_IMPORT = 4104
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        scope.cancel()
        super.onDestroy()
    }
}