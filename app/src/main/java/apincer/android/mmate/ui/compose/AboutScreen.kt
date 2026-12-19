package apincer.android.mmate.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import apincer.android.mmate.R
import apincer.music.core.Constants

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    appVersion: String,
    pieEntries: List<PieEntry>,
    librarySummary: String = "",
    storageStatusText: String = "",
    onBackClick: () -> Unit
) {
    val scrollState = rememberScrollState()
    var selectedLegend by remember { mutableStateOf(Constants.LEGEND_HIRES) }
    val shareLibraryDescription = stringResource(R.string.cd_about_share_library)
    val openGooglePlayDescription = stringResource(R.string.cd_about_open_google_play)
    val openGitHubDescription = stringResource(R.string.cd_about_open_github)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.about_musicmate_title),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_baseline_arrow_back_24),
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MusicMateDesignTokens.Surfaces.Canvas
                )
            )
        },
        containerColor = Color(0xFF0A0A0A)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ── 1. App Header Hero ──────────────────────────────────────────
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF16161E),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x1FFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF22222E)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_nav_musicmate_menu),
                            contentDescription = null,
                            tint = MusicMateDesignTokens.Brand.Gold,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "MusicMate Audiophile Player",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Version $appVersion",
                            color = MusicMateDesignTokens.Brand.Gold,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Bit-Perfect Streaming, Crafted for the Music You Love",
                            color = Color(0xFFB0B0B0),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            // ── 2. Library Quality Breakdown Donut Chart ────────────────────
            if (pieEntries.isNotEmpty()) {
                val context = LocalContext.current
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF16161E),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x1FFFFFFF)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Text(
                            text = "LIBRARY QUALITY DISTRIBUTION",
                            color = MusicMateDesignTokens.Brand.Gold,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        if (librarySummary.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = librarySummary,
                                color = Color(0x99FFFFFF),
                                fontSize = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        QualityPieChart(
                            entries = pieEntries,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // ── Share Library Snapshot Button (Viral / Social Promo) ──
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = {
                                val totalTracks = pieEntries.sumOf { it.value.toInt() }
                                val breakdown = pieEntries.joinToString("\n") { entry ->
                                    val pct = if (totalTracks > 0) (entry.value / totalTracks * 100).toInt() else 0
                                    "  • ${entry.label}: ${entry.value.toInt()} tracks ($pct%)"
                                }
                                val shareText = buildString {
                                    appendLine("🎼 My Audiophile Collection on MusicMate v$appVersion")
                                    appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
                                    appendLine("📊 Total Tracks: $totalTracks")
                                    if (librarySummary.isNotEmpty()) appendLine("💾 $librarySummary")
                                    appendLine(breakdown)
                                    appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
                                    appendLine("⚡ Clean up your music library, inspect audio quality, and stream your collection to your Hi-Fi.")
                                    appendLine("🔗 https://github.com/thawee/musicmate")
                                }
                                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_SUBJECT, "My MusicMate Collection")
                                    putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(android.content.Intent.createChooser(intent, "Share Library Snapshot"))
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0x2BFFD700),
                                contentColor = MusicMateDesignTokens.Brand.Gold
                            ),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x66FFD700)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = shareLibraryDescription
                                }
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_baseline_share_24),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.about_share_library),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // ── 3. Marquee Architectural Superpowers Showcase ────────────────
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF16161E),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x1FFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "CORE CAPABILITIES",
                        color = MusicMateDesignTokens.Brand.Gold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )

                    FeatureItem(
                        iconRes = R.drawable.rounded_music_cast_24,
                        title = "DLNA Media Server",
                        desc = "Players on your network play your files as they are, with no conversion, including 24-bit / 192 kHz and DSD."
                    )
                    FeatureItem(
                        iconRes = R.drawable.rounded_style_24,
                        title = "Tag Editor & Cover Art",
                        desc = "Edit the tags of MP3, FLAC, M4A, WAV, AIFF and DSF files, and put cover art into the file."
                    )
                    FeatureItem(
                        iconRes = R.drawable.rounded_equalizer_24,
                        title = "Quality & Playback Tools",
                        desc = "Measure the dynamic range of each file, control the volume of a DLNA player, and stop music with a sleep timer."
                    )
                }
            }

            // ── 4. The Audiophile Philosophy Manifesto ───────────────────────
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF12121A),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x33FFD700)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "THE AUDIOPHILE PHILOSOPHY",
                        color = MusicMateDesignTokens.Brand.Gold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "“MusicMate is engineered for listeners who believe that sound reproduction should be authentic, bit-perfect, and dynamic — preserving the master studio intent without artificial coloration.”",
                        color = Color(0xFFE0E0E0),
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                    )
                }
            }

            // ── 5. Audio Format & Quality Encyclopedia ──────────────────────
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF16161E),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x1FFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text(
                        text = "AUDIO QUALITY TIERS",
                        color = MusicMateDesignTokens.Brand.Gold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    // Tier Selectors
                    val tiers = listOf(
                        Constants.LEGEND_HIRES to "Hi-Res",
                        Constants.LEGEND_DSD to "DSD",
                        Constants.LEGEND_STUDIO to "24-Bit",
                        Constants.LEGEND_CD to "Lossless",
                        Constants.LEGEND_MQA to "MQA",
                        Constants.LEGEND_LOSSY to "Lossy"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tiers.take(3).forEach { (key, label) ->
                            TierPill(
                                label = label,
                                isSelected = selectedLegend == key,
                                onClick = { selectedLegend = key },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tiers.drop(3).forEach { (key, label) ->
                            TierPill(
                                label = label,
                                isSelected = selectedLegend == key,
                                onClick = { selectedLegend = key },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Selected Tier Specs Box
                    val tierDetails = getTierDetails(selectedLegend)
                    Surface(
                        color = Color(0xFF0F0F14),
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x14FFFFFF)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = tierDetails.title,
                                color = tierDetails.accentColor,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = tierDetails.description,
                                color = Color(0xFFDDDDDD),
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Formats: ${tierDetails.formats}",
                                color = Color(0xFF9E9E9E),
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "Resolution: ${tierDetails.resolution}",
                                color = Color(0xFF9E9E9E),
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            // ── 6. Connect & Community ───────────────────────────────────────
            val ctx = LocalContext.current
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF16161E),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x1FFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "CONNECT & SUPPORT",
                        color = MusicMateDesignTokens.Brand.Gold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )

                    val proStore = remember { apincer.android.mmate.pro.Pro.store(ctx) }
                    val proUnlocked by proStore.isPro.collectAsState()
                    // Only the Google Play build has a store listing to rate
                    if (proStore.sellsPro) OutlinedButton(
                        onClick = {
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=apincer.android.mmate"))
                            try { ctx.startActivity(intent) } catch (e: Exception) {}
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MusicMateDesignTokens.Surfaces.BorderPrimary),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = openGooglePlayDescription
                            }
                    ) {
                        Icon(painterResource(id = R.drawable.ic_baseline_star_24), contentDescription = null, tint = MusicMateDesignTokens.Brand.Gold, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.about_rate_google_play), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }

                    OutlinedButton(
                        onClick = {
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/thawee/musicmate"))
                            try { ctx.startActivity(intent) } catch (e: Exception) {}
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MusicMateDesignTokens.Surfaces.BorderPrimary),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = openGitHubDescription
                            }
                    ) {
                        Icon(painterResource(id = R.drawable.ic_baseline_open_in_new_24), contentDescription = null, tint = Color(0xFF00E5FF), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.about_github_source), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }

                    if (proUnlocked || !proStore.sellsPro) {
                        Text(
                            text = stringResource(if (proStore.sellsPro) R.string.pro_active else R.string.pro_included),
                            color = MusicMateDesignTokens.Text.Secondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else {
                        OutlinedButton(
                            onClick = { (ctx as? android.app.Activity)?.let { apincer.android.mmate.pro.ProGate.show(it, null) } },
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MusicMateDesignTokens.Brand.Gold),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.pro_title), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    OutlinedButton(
                        onClick = { ctx.startActivity(apincer.android.mmate.ui.LicensesActivity.createIntent(ctx)) },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MusicMateDesignTokens.Surfaces.BorderPrimary),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.about_open_source_licenses), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureItem(
    iconRes: Int,
    title: String,
    desc: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF22222E)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = MusicMateDesignTokens.Brand.Gold,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = desc,
                color = Color(0xFFB0B0B0),
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun TierPill(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) Color(0x33FFD700) else Color(0xFF1F1F28))
            .border(
                1.dp,
                if (isSelected) MusicMateDesignTokens.Brand.Gold else Color(0x1FFFFFFF),
                RoundedCornerShape(8.dp)
            )
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isSelected) MusicMateDesignTokens.Brand.Gold else Color.White,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private data class TierInfo(
    val title: String,
    val description: String,
    val formats: String,
    val resolution: String,
    val accentColor: Color
)

private fun getTierDetails(key: String): TierInfo {
    return when (key) {
        Constants.LEGEND_HIRES -> TierInfo(
            title = "Hi-Res (24-bit / 96 kHz and up)",
            description = "Lossless audio at 24-bit and 96 kHz or higher, the Japan Audio Society rule for Hi-Res.",
            formats = "FLAC, ALAC (M4A), WAV, AIFF",
            resolution = "24-bit / 96 kHz to 384 kHz",
            accentColor = Color(0xFFFFD700)
        )
        Constants.LEGEND_DSD -> TierInfo(
            title = "DSD (Direct Stream Digital)",
            description = "1-bit audio at a very high sample rate, the format of SACD.",
            formats = "DSF",
            resolution = "1-bit / 2.8224 MHz (DSD64) to 22.5792 MHz (DSD512)",
            accentColor = Color(0xFF00E5FF)
        )
        Constants.LEGEND_STUDIO -> TierInfo(
            title = "24-bit Lossless (below 96 kHz)",
            description = "Lossless audio at 24-bit and a sample rate below 96 kHz. 24-bit has more headroom than a CD.",
            formats = "FLAC, ALAC (M4A), WAV, AIFF",
            resolution = "24-bit / 44.1 kHz to 88.2 kHz",
            accentColor = Color(0xFFFFC107)
        )
        Constants.LEGEND_CD -> TierInfo(
            title = "16-bit Lossless (CD quality)",
            description = "Lossless audio at 16-bit, the bit depth of a CD. No audio detail is removed.",
            formats = "FLAC, ALAC (M4A), WAV, AIFF",
            resolution = "16-bit, usually 44.1 kHz (1411 kbps) or 48 kHz",
            accentColor = Color(0xFF64B5F6)
        )
        Constants.LEGEND_MQA -> TierInfo(
            title = "MQA (Master Quality Authenticated)",
            description = "MusicMate finds MQA from the file's tags or audio. It does not decode MQA, so an MQA decoder or DAC must unfold it.",
            formats = "FLAC (MQA and MQA Studio)",
            resolution = "Usually 24-bit / 44.1 kHz or 48 kHz",
            accentColor = Color(0xFFE040FB)
        )
        else -> TierInfo(
            title = "Lossy Audio",
            description = "Smaller files that remove some audio detail to save space. Good for everyday listening.",
            formats = "MP3, AAC (M4A)",
            resolution = "128 kbps to 320 kbps CBR/VBR",
            accentColor = Color(0xFF9E9E9E)
        )
    }
}
