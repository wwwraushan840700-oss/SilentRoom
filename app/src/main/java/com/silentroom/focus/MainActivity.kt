
package com.silentroom.focus

import android.widget.Toast
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.ceil
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.silentroom.focus.ui.theme.SilentRoomTheme

const val PREFS_NAME = "silentroom_prefs"
const val KEY_BLOCKED_PACKAGES = "blocked_packages"
const val KEY_ALLOW_ALL_APPS = "allow_all_apps"
const val KEY_DEFAULT_APP_LIMIT_MIN = "default_app_limit_min"
const val KEY_EXCLUDED_PACKAGES = "excluded_packages"

private fun appLimitKey(packageName: String) =
    "app_limit_$packageName"

private fun loadAppLimit(context: Context, packageName: String): Int {
    return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getInt(appLimitKey(packageName), 10)
        .coerceIn(1, 180)
}

private fun saveAppLimit(
    context: Context,
    packageName: String,
    minutes: Int
) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putInt(appLimitKey(packageName), minutes)
        .apply()
}

data class TargetApp(
    val name: String,
    val packageName: String,
    val isBlocked: Boolean,
    val limitMinutes: Int = 10
)

private val BackgroundTop = Color(0xFF070B16)
private val SurfaceDark = Color(0xFF111A2B)
private val Cyan = Color(0xFF27D9F2)
private val Blue = Color(0xFF397BFF)
private val Purple = Color(0xFF9B5CFF)
private val Muted = Color(0xFF9AAAC2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            SilentRoomTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    BackgroundTop,
                                    Color(0xFF101A30),
                                    Color(0xFF080C18)
                                )
                            )
                        )
                ) {
                    InstalledAppsScreen(Modifier.fillMaxSize())
                }
            }
        }
    }
}

private fun saveBlockedPackages(
    context: Context,
    packages: Set<String>
) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putStringSet(KEY_BLOCKED_PACKAGES, packages)
        .apply()
}

private fun saveScheduleEnabled(
    context: Context,
    enabled: Boolean
) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_SCHEDULE_ENABLED, enabled)
        .apply()
}

private fun loadScheduleEnabled(context: Context): Boolean =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_SCHEDULE_ENABLED, false)

private fun loadBlockedPackages(context: Context): Set<String> =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getStringSet(KEY_BLOCKED_PACKAGES, emptySet())
        ?.toSet() ?: emptySet()

private fun loadExcludedPackages(context: Context): Set<String> =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())
        ?.toSet() ?: emptySet()

private fun getLaunchableApps(context: Context): List<TargetApp> {
    val savedPackages = loadBlockedPackages(context)
    val pm = context.packageManager

    val launcherIntent = Intent(
        Intent.ACTION_MAIN,
        null
    ).addCategory(Intent.CATEGORY_LAUNCHER)

    val resolved =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

    return resolved.mapNotNull { info ->
        val pkg = info.activityInfo?.packageName
            ?: return@mapNotNull null

        if (pkg == context.packageName) {
            return@mapNotNull null
        }

        val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()

        if (label.isBlank()) {
            return@mapNotNull null
        }

        TargetApp(
            name = label,
            packageName = pkg,
            isBlocked = pkg in savedPackages,
            limitMinutes = loadAppLimit(context, pkg)
        )
    }
        .distinctBy { it.packageName }
        .sortedBy { it.name.lowercase() }
}

@Composable
fun InstalledAppsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun readStats(): Triple<Int, Int, Int> {
        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        return Triple(
            prefs.getInt("locks_triggered_count", 0),
            prefs.getInt(KEY_FOCUS_SCORE, 100),
            prefs.getInt(KEY_ALERTS_SENT_COUNT, 0)
        )
    }

    val initial = readStats()

    var locks by remember { mutableIntStateOf(initial.first) }
    var score by remember { mutableIntStateOf(initial.second) }
    var alerts by remember { mutableIntStateOf(initial.third) }

    var scheduleEnabled by remember {
        mutableStateOf(loadScheduleEnabled(context))
    }

    var allowAllApps by remember {
        mutableStateOf(
            context.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            ).getBoolean(KEY_ALLOW_ALL_APPS, false)
        )
    }

    var excludedPackages by remember {
        mutableStateOf(loadExcludedPackages(context))
    }

    var statusText by remember { mutableStateOf("") }

    var settingsMenuExpanded by remember {
        mutableStateOf(false)
    }

    val apps = remember {
        mutableStateListOf<TargetApp>().apply {
            addAll(getLaunchableApps(context))
        }
    }

    val selectedCount = apps.count { app ->
        if (allowAllApps) {
            app.packageName !in excludedPackages
        } else {
            app.isBlocked
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val latest = readStats()

                locks = latest.first
                score = latest.second
                alerts = latest.third

                scheduleEnabled = loadScheduleEnabled(context)

                val prefs = context.getSharedPreferences(
                    PREFS_NAME,
                    Context.MODE_PRIVATE
                )

                allowAllApps = prefs.getBoolean(
                    KEY_ALLOW_ALL_APPS,
                    false
                )

                excludedPackages = loadExcludedPackages(context)
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LazyColumn(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 18.dp,
            bottom = 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Cyan, Blue, Purple)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "SR",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 19.sp
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        "SilentRoom",
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.ExtraBold
                    )

                    Text(
                        "YOUR SPACE. YOUR FOCUS.",
                        color = Muted,
                        fontSize = 10.sp,
                        letterSpacing = 2.sp
                    )
                }

                Box {
                    Surface(
                        onClick = {
                            settingsMenuExpanded = true
                        },
                        color = Color(0x2227D9F2),
                        shape = CircleShape,
                        border = BorderStroke(
                            1.dp,
                            Color(0x5537DDF5)
                        )
                    ) {
                        Box(
                            Modifier.size(42.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "⋮",
                                color = Cyan,
                                fontSize = 27.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = settingsMenuExpanded,
                        onDismissRequest = {
                            settingsMenuExpanded = false
                        }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text("Enable Accessibility Service")
                            },
                            onClick = {
                                settingsMenuExpanded = false
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_ACCESSIBILITY_SETTINGS
                                    )
                                )
                            },
                            leadingIcon = {
                                Text("♿", fontSize = 17.sp)
                            }
                        )

                        DropdownMenuItem(
                            text = {
                                Text("Enable Notification Access")
                            },
                            onClick = {
                                settingsMenuExpanded = false
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                                    )
                                )
                            },
                            leadingIcon = {
                                Text("🔔", fontSize = 17.sp)
                            }
                        )

                        DropdownMenuItem(
                            text = {
                                Text("Allow Display Over Other Apps")
                            },
                            onClick = {
                                settingsMenuExpanded = false
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse(
                                            "package:${context.packageName}"
                                        )
                                    )
                                )
                            },
                            leadingIcon = {
                                Text("▣", fontSize = 17.sp)
                            }
                        )

                        HorizontalDivider()

                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Save Focus Settings",
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            onClick = {
                                settingsMenuExpanded = false

                                val blocked = apps.filter {
                                    it.isBlocked
                                }

                                saveBlockedPackages(
                                    context,
                                    blocked.map {
                                        it.packageName
                                    }.toSet()
                                )

                                context.getSharedPreferences(
                                    PREFS_NAME,
                                    Context.MODE_PRIVATE
                                ).edit()
                                    .putStringSet(
                                        KEY_EXCLUDED_PACKAGES,
                                        excludedPackages
                                    )
                                    .putBoolean(
                                        KEY_ALLOW_ALL_APPS,
                                        allowAllApps
                                    )
                                    .apply()

                                saveScheduleEnabled(
                                    context,
                                    scheduleEnabled
                                )

                                statusText =
                                    if (allowAllApps) {
                                        "Saved · $selectedCount apps protected"
                                    } else if (blocked.isEmpty()) {
                                        "Saved · No apps selected"
                                    } else {
                                        "Saved · ${blocked.size} apps protected"
                                    }

                                Toast.makeText(
                                    context,
                                    "Settings Saved Successfully!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            leadingIcon = {
                                Text("✓", color = Cyan, fontSize = 19.sp)
                            }
                        )
                    }
                }
            }
        }

        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF173B62),
                                Color(0xFF24204B),
                                Color(0xFF151C32)
                            )
                        )
                    )
                    .padding(20.dp)
            ) {
                Text(
                    "STAY IN CONTROL",
                    color = Color(0xFFB9EFFF),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    "Make time for\nwhat matters.",
                    color = Color.White,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    "Choose distracting apps and let SilentRoom protect your focus.",
                    color = Color(0xFFD0D9EA),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )

                Spacer(Modifier.height(16.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$selectedCount apps protected",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )

                    Spacer(Modifier.weight(1f))

                    Text(
                        "EDIT LIST ↓",
                        color = Cyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    "FOCUS SCORE",
                    "$score",
                    "points",
                    Modifier.weight(1f),
                    Cyan
                )

                MetricCard(
                    "LOCKS",
                    "$locks",
                    "triggered",
                    Modifier.weight(1f),
                    Purple
                )

                MetricCard(
                    "TIME SAVED",
                    "${locks * 5}",
                    "est. minutes",
                    Modifier.weight(1f),
                    Color(0xFF75D6A5)
                )
            }
        }

        item {
            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(
                    1.dp,
                    if (scheduleEnabled) Color(0x6642CFF4)
                    else Color(0x223D5575)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Color(0x2227D9F2)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("◷", color = Cyan, fontSize = 24.sp)
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(Modifier.weight(1f)) {
                        Text(
                            "Focus schedule",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )

                        Text(
                            if (scheduleEnabled)
                                "Active · 9:00 AM – 5:00 PM"
                            else
                                "Disabled · blocking runs 24/7",
                            color = Muted,
                            fontSize = 11.sp
                        )
                    }

                    Switch(
                        checked = scheduleEnabled,
                        onCheckedChange = {
                            scheduleEnabled = it
                            saveScheduleEnabled(context, it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Blue,
                            uncheckedThumbColor = Color(0xFFB8C5D8),
                            uncheckedTrackColor = Color(0xFF344258)
                        )
                    )
                }
            }
        }

        item {
            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(
                    1.dp,
                    if (allowAllApps) Cyan else Color(0x5541CFF1)
                )
            ) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Allow All Apps",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            "Protect all apps except individually disabled apps",
                            color = Muted,
                            fontSize = 11.sp
                        )
                    }

                    Switch(
                        checked = allowAllApps,
                        onCheckedChange = {
                            allowAllApps = it

                            context.getSharedPreferences(
                                PREFS_NAME,
                                Context.MODE_PRIVATE
                            ).edit()
                                .putBoolean(KEY_ALLOW_ALL_APPS, it)
                                .apply()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Blue,
                            checkedBorderColor = Cyan,
                            uncheckedThumbColor = Color(0xFFB8C5D8),
                            uncheckedTrackColor = Color(0xFF344258),
                            uncheckedBorderColor = Color(0xFF60718A)
                        )
                    )
                }
            }
        }

        item {
            FocusTimerCard(context)
        }

        item {
            DailyProgressCard(context)
        }

        item {
            AchievementBadgesCard(context)
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Your app list",
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "Select apps you want SilentRoom to guard",
                        color = Muted,
                        fontSize = 11.sp
                    )
                }

                Text(
                    "${apps.size} FOUND",
                    color = Cyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        items(
            apps,
            key = { it.packageName }
        ) { app ->

            val isAppProtected = if (allowAllApps) {
                app.packageName !in excludedPackages
            } else {
                app.isBlocked
            }

            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(17.dp),
                border = BorderStroke(
                    1.dp,
                    if (isAppProtected)
                        Color(0x7741CFF1)
                    else
                        Color(0x223D5575)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(
                        horizontal = 14.dp,
                        vertical = 10.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isAppProtected)
                                    Color(0x2237D9F2)
                                else
                                    Color(0xFF202B40)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            app.name.take(1).uppercase(),
                            color = if (isAppProtected)
                                Cyan
                            else
                                Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(Modifier.weight(1f)) {
                        Text(
                            app.name,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )

                        Text(
                            if (isAppProtected)
                                "Protected by SilentRoom"
                            else
                                "Not protected",
                            color = if (isAppProtected) Cyan else Muted,
                            fontSize = 10.sp
                        )

                        Spacer(Modifier.height(8.dp))

                        var expanded by remember(app.packageName) {
                            mutableStateOf(false)
                        }

                        Box {
                            OutlinedButton(
                                onClick = { expanded = true },
                                contentPadding = PaddingValues(
                                    horizontal = 10.dp,
                                    vertical = 4.dp
                                )
                            ) {
                                Text(
                                    "${app.limitMinutes} min limit",
                                    color = Cyan,
                                    fontSize = 10.sp
                                )
                            }

                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                listOf(
                                    5, 10, 15, 20, 30, 45, 60
                                ).forEach { minutes ->
                                    DropdownMenuItem(
                                        text = { Text("$minutes minutes") },
                                        onClick = {
                                            saveAppLimit(
                                                context,
                                                app.packageName,
                                                minutes
                                            )

                                            val index = apps.indexOfFirst {
                                                it.packageName == app.packageName
                                            }

                                            if (index >= 0) {
                                                apps[index] = apps[index].copy(
                                                    limitMinutes = minutes
                                                )
                                            }

                                            expanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Switch(
                        checked = isAppProtected,
                        enabled = true,
                        onCheckedChange = { checked ->

                            if (allowAllApps) {
                                val updated =
                                    excludedPackages.toMutableSet()

                                if (checked) {
                                    updated.remove(app.packageName)
                                } else {
                                    updated.add(app.packageName)
                                }

                                excludedPackages = updated.toSet()

                                context.getSharedPreferences(
                                    PREFS_NAME,
                                    Context.MODE_PRIVATE
                                ).edit()
                                    .putStringSet(
                                        KEY_EXCLUDED_PACKAGES,
                                        updated
                                    )
                                    .apply()

                            } else {
                                val index = apps.indexOfFirst {
                                    it.packageName == app.packageName
                                }

                                if (index >= 0) {
                                    apps[index] = app.copy(
                                        isBlocked = checked
                                    )
                                }

                                if (!checked) {
                                    context.getSharedPreferences(
                                        PREFS_NAME,
                                        Context.MODE_PRIVATE
                                    ).edit()
                                        .putInt(
                                            "session_solved_${app.packageName}",
                                            0
                                        )
                                        .apply()
                                }
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Cyan,
                            checkedBorderColor = Cyan,
                            uncheckedThumbColor = Color(0xFFB8C5D8),
                            uncheckedTrackColor = Color(0xFF344258),
                            uncheckedBorderColor = Color(0xFF60718A)
                        )
                    )
                }
            }
        }

        if (statusText.isNotBlank()) {
            item {
                Text(
                    statusText,
                    color = Cyan,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Color(0x2237D9F2),
                            RoundedCornerShape(12.dp)
                        )
                        .padding(12.dp)
                )
            }
        }

        item {
            Text(
                "Accountability alerts sent: $alerts",
                color = Muted,
                fontSize = 10.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    caption: String,
    modifier: Modifier,
    accent: Color
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(17.dp),
        border = BorderStroke(1.dp, Color(0x223D5575)),
        modifier = modifier
    ) {
        Column(
            Modifier.padding(
                horizontal = 10.dp,
                vertical = 14.dp
            )
        ) {
            Text(
                title,
                color = Muted,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                maxLines = 1
            )

            Spacer(Modifier.height(7.dp))

            Text(
                value,
                color = accent,
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                caption,
                color = Muted,
                fontSize = 9.sp
            )
        }
    }
}

@Composable
private fun FocusTimerCard(context: Context) {
    val prefs = remember {
        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )
    }

    var selectedMinutes by remember {
        mutableIntStateOf(
            prefs.getInt("focus_timer_duration_min", 25)
                .coerceIn(1, 180)
        )
    }

    var completedSessions by remember {
        mutableIntStateOf(
            prefs.getInt("focus_sessions_completed", 0)
        )
    }

    var endTimeMillis by remember {
        mutableLongStateOf(
            prefs.getLong("focus_timer_end_ms", 0L)
        )
    }

    var isRunning by remember {
        mutableStateOf(
            endTimeMillis > System.currentTimeMillis()
        )
    }

    var remainingSeconds by remember {
        mutableIntStateOf(
            if (endTimeMillis > System.currentTimeMillis()) {
                ceil(
                    (endTimeMillis - System.currentTimeMillis()) / 1000.0
                ).toInt()
            } else {
                selectedMinutes * 60
            }
        )
    }

    var justCompleted by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(isRunning, endTimeMillis) {
        while (isRunning) {
            val left = ceil(
                (endTimeMillis - System.currentTimeMillis()) / 1000.0
            ).toInt().coerceAtLeast(0)

            remainingSeconds = left

            if (left <= 0) {
                isRunning = false
                endTimeMillis = 0L

                prefs.edit()
                    .remove("focus_timer_end_ms")
                    .apply()

                completedSessions += 1

                prefs.edit()
                    .putInt(
                        "focus_sessions_completed",
                        completedSessions
                    )
                    .apply()

                recordCompletedFocusSession(
                    context,
                    selectedMinutes
                )

                justCompleted = true
                break
            }

            delay(500L)
        }
    }

    val minutes = remainingSeconds / 60
    val seconds = remainingSeconds % 60
    val timerText = "%02d:%02d".format(minutes, seconds)

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            1.dp,
            if (isRunning) Color(0x8841DDF2)
            else Color(0x223D5575)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "FOCUS TIMER",
                        color = Cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.8.sp
                    )

                    Text(
                        "Make this session count",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    "$completedSessions completed",
                    color = Muted,
                    fontSize = 10.sp
                )
            }

            Spacer(Modifier.height(12.dp))

            Text(
                timerText,
                color = if (isRunning) Cyan else Color.White,
                fontSize = 42.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp
            )

            Text(
                if (isRunning)
                    "Stay focused · timer running"
                else
                    "Choose a session and begin",
                color = Muted,
                fontSize = 11.sp
            )

            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(25, 45, 60).forEach { value ->
                    val selected = selectedMinutes == value

                    Surface(
                        onClick = {
                            if (!isRunning) {
                                selectedMinutes = value
                                remainingSeconds = value * 60
                                justCompleted = false

                                prefs.edit()
                                    .putInt(
                                        "focus_timer_duration_min",
                                        value
                                    )
                                    .apply()
                            }
                        },
                        enabled = !isRunning,
                        color = if (selected)
                            Color(0x3337D9F2)
                        else
                            Color(0xFF1B2940),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selected) Cyan
                            else Color(0x223D5575)
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "$value min",
                                color = if (selected)
                                    Cyan
                                else
                                    Color(0xFFD4DEEF),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Button(
                    onClick = {
                        justCompleted = false

                        if (isRunning) {
                            remainingSeconds = ceil(
                                (endTimeMillis - System.currentTimeMillis()) / 1000.0
                            ).toInt().coerceAtLeast(0)

                            isRunning = false
                            endTimeMillis = 0L

                            prefs.edit()
                                .remove("focus_timer_end_ms")
                                .apply()
                        } else {
                            if (remainingSeconds <= 0) {
                                remainingSeconds = selectedMinutes * 60
                            }

                            endTimeMillis =
                                System.currentTimeMillis() +
                                        remainingSeconds * 1000L

                            prefs.edit()
                                .putLong(
                                    "focus_timer_end_ms",
                                    endTimeMillis
                                )
                                .apply()

                            isRunning = true
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Blue
                    )
                ) {
                    Text(
                        if (isRunning) "PAUSE" else "START FOCUS",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }

                OutlinedButton(
                    onClick = {
                        isRunning = false
                        endTimeMillis = 0L
                        remainingSeconds = selectedMinutes * 60
                        justCompleted = false

                        prefs.edit()
                            .remove("focus_timer_end_ms")
                            .apply()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        Color(0x664E9ACB)
                    )
                ) {
                    Text(
                        "RESET",
                        color = Color(0xFFDCEBFA),
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            if (justCompleted) {
                Spacer(Modifier.height(10.dp))

                Text(
                    "Session complete! Great work.",
                    color = Color(0xFF75D6A5),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

private fun dayKey(calendar: Calendar): String =
    SimpleDateFormat(
        "yyyy-MM-dd",
        Locale.US
    ).format(calendar.time)

private fun recordCompletedFocusSession(
    context: Context,
    durationMinutes: Int
) {
    val prefs = context.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    val today = dayKey(Calendar.getInstance())
    val todayMinutesKey = "analytics_minutes_$today"
    val todaySessionsKey = "analytics_sessions_$today"

    prefs.edit()
        .putInt(
            todayMinutesKey,
            prefs.getInt(todayMinutesKey, 0) + durationMinutes
        )
        .putInt(
            todaySessionsKey,
            prefs.getInt(todaySessionsKey, 0) + 1
        )
        .apply()
}

@Composable
private fun DailyProgressCard(context: Context) {
    val prefs = remember {
        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )
    }

    var refresh by remember {
        mutableIntStateOf(0)
    }

    DisposableEffect(prefs) {
        val listener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                refresh++
            }

        prefs.registerOnSharedPreferenceChangeListener(listener)

        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    val refreshVersion = refresh
    val todayCalendar = Calendar.getInstance()
    val today = dayKey(todayCalendar)

    val todayMinutes = remember(refreshVersion) {
        prefs.getInt("analytics_minutes_$today", 0)
    }

    val todaySessions = remember(refreshVersion) {
        prefs.getInt("analytics_sessions_$today", 0)
    }

    val goalMinutes = 240

    val progress = (
            todayMinutes.toFloat() / goalMinutes
            ).coerceIn(0f, 1f)

    val week = remember(refreshVersion) {
        (6 downTo 0).map { offset ->
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, -offset)
            }

            val key = dayKey(cal)

            val label = SimpleDateFormat(
                "EEE",
                Locale.getDefault()
            ).format(cal.time)

            label to prefs.getInt(
                "analytics_minutes_$key",
                0
            )
        }
    }

    var streak = 0

    val cursor = Calendar.getInstance()

    if (
        prefs.getInt(
            "analytics_sessions_${dayKey(cursor)}",
            0
        ) == 0
    ) {
        cursor.add(Calendar.DAY_OF_YEAR, -1)
    }

    while (
        prefs.getInt(
            "analytics_sessions_${dayKey(cursor)}",
            0
        ) > 0 && streak < 365
    ) {
        streak++
        cursor.add(Calendar.DAY_OF_YEAR, -1)
    }

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            1.dp,
            Color(0x334E9ACB)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                "DAILY PROGRESS",
                color = Cyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.8.sp
            )

            Spacer(Modifier.height(5.dp))

            Text(
                "Your focus, measured",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    "TODAY FOCUSED",
                    "${todayMinutes / 60}h ${todayMinutes % 60}m",
                    "of 4 hour goal",
                    Modifier.weight(1f),
                    Cyan
                )

                MetricCard(
                    "SESSIONS",
                    "$todaySessions",
                    "completed today",
                    Modifier.weight(1f),
                    Purple
                )

                MetricCard(
                    "STREAK",
                    "$streak",
                    "days",
                    Modifier.weight(1f),
                    Color(0xFF75D6A5)
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "4-hour daily goal",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    "${(progress * 100).toInt()}%",
                    color = Cyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(7.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(9.dp)
                    .clip(CircleShape),
                color = Cyan,
                trackColor = Color(0xFF26364E)
            )

            Spacer(Modifier.height(16.dp))

            Text(
                "LAST 7 DAYS · FOCUS MINUTES",
                color = Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )

            Spacer(Modifier.height(10.dp))

            val maxMinutes = (
                    week.maxOfOrNull { it.second } ?: 0
                    ).coerceAtLeast(60)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                week.forEachIndexed { index, (label, minutes) ->
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(
                            if (minutes > 0) "$minutes" else "",
                            color = Muted,
                            fontSize = 8.sp,
                            maxLines = 1
                        )

                        Spacer(Modifier.height(4.dp))

                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(
                                    (
                                            64f * minutes / maxMinutes
                                            ).coerceAtLeast(
                                            if (minutes > 0) 5f else 2f
                                        ).dp
                                )
                                .clip(
                                    RoundedCornerShape(
                                        topStart = 5.dp,
                                        topEnd = 5.dp
                                    )
                                )
                                .background(
                                    if (index == 6) Cyan else Blue
                                )
                        )

                        Spacer(Modifier.height(5.dp))

                        Text(
                            label,
                            color = Muted,
                            fontSize = 9.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                "Progress is recorded when a focus timer finishes. Past days start at zero until sessions are completed.",
                color = Muted,
                fontSize = 9.sp,
                lineHeight = 13.sp
            )
        }
    }
}


@Composable
private fun AchievementBadgesCard(
    context: Context
) {
    val prefs = remember {
        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )
    }

    var refresh by remember {
        mutableIntStateOf(0)
    }

    DisposableEffect(prefs) {
        val listener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                refresh++
            }

        prefs.registerOnSharedPreferenceChangeListener(listener)

        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    val refreshVersion = refresh

    val sessions = remember(refreshVersion) {
        prefs.getInt("focus_sessions_completed", 0)
    }

    val streak = remember(refreshVersion) {
        val today = dayKey(Calendar.getInstance())
        val cursor = Calendar.getInstance()

        if (
            prefs.getInt(
                "analytics_sessions_$today",
                0
            ) == 0
        ) {
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }

        var count = 0

        while (
            prefs.getInt(
                "analytics_sessions_${dayKey(cursor)}",
                0
            ) > 0 && count < 365
        ) {
            count++
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }

        count
    }

    val badges = listOf(
        Triple("🥉", "First Focus", sessions >= 1),
        Triple("🥈", "7-Day Streak", streak >= 7),
        Triple("🥇", "30-Day Streak", streak >= 30)
    )

    var popupBadge by remember {
        mutableStateOf<String?>(null)
    }

    LaunchedEffect(sessions, streak) {
        val unlocked = badges
            .filter { it.third }
            .map { it.second }

        val initialized = prefs.getBoolean(
            "achievement_initialized",
            false
        )

        if (!initialized) {
            prefs.edit()
                .putBoolean(
                    "achievement_initialized",
                    true
                )
                .putStringSet(
                    "achievement_seen",
                    unlocked.toSet()
                )
                .apply()
        } else {
            val seen = prefs.getStringSet(
                "achievement_seen",
                emptySet()
            )?.toSet() ?: emptySet()

            val newBadge = unlocked.firstOrNull {
                it !in seen
            }

            if (newBadge != null) {
                popupBadge = newBadge

                prefs.edit()
                    .putStringSet(
                        "achievement_seen",
                        seen + newBadge
                    )
                    .apply()
            }
        }
    }

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            1.dp,
            Color(0x334E9ACB)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(16.dp)
        ) {
            Text(
                "ACHIEVEMENTS",
                color = Cyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.8.sp
            )

            Spacer(Modifier.height(6.dp))

            Text(
                "Your focus milestones",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))

            badges.forEach { (emoji, name, unlocked) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        emoji,
                        fontSize = 28.sp
                    )

                    Spacer(Modifier.width(12.dp))

                    Column(
                        Modifier.weight(1f)
                    ) {
                        Text(
                            name,
                            color = if (unlocked)
                                Color.White
                            else
                                Muted,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            if (unlocked)
                                "Achievement unlocked!"
                            else
                                "Keep focusing to unlock",
                            color = Muted,
                            fontSize = 10.sp
                        )
                    }

                    Text(
                        if (unlocked)
                            "UNLOCKED"
                        else
                            "LOCKED",
                        color = if (unlocked)
                            Color(0xFF75D6A5)
                        else
                            Muted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (popupBadge != null) {
        AlertDialog(
            onDismissRequest = {
                popupBadge = null
            },
            containerColor = SurfaceDark,
            title = {
                Text(
                    "🏆 Congratulations!",
                    color = Cyan,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "🎉",
                        fontSize = 48.sp
                    )

                    Spacer(Modifier.height(12.dp))

                    Text(
                        popupBadge ?: "",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "You unlocked a new achievement!",
                        color = Muted,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        popupBadge = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Blue
                    )
                ) {
                    Text("Awesome!")
                }
            }
        )
    }
}