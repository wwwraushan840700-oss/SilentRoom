package com.silentroom.focus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.silentroom.focus.ui.theme.SilentRoomTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.random.Random

const val KEY_ALERTS_SENT_COUNT = "alerts_sent_count"
const val KEY_FOCUS_SCORE = "focus_score"

data class BrainChallenge(
    val category: String,
    val question: String,
    val options: List<String>,
    val correctAnswer: String
)

class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Back dabane se lock screen band na ho
            }
        })

        val blockedPkg = intent.getStringExtra("blocked_package") ?: "Distracting App"
        val blockedAppName = resolveAppName(blockedPkg)

        setContent {
            SilentRoomTheme {
                Scaffold(
                    containerColor = Color.Transparent,
                    modifier = Modifier.fillMaxSize()
                ) { innerPadding ->
                    SilentRoomAnimatedBackdrop {
                        LockChallengeScreen(
                            blockedAppName = blockedAppName,
                            blockedPackage = blockedPkg,
                            onCompletedThreeQuestions = {
                                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                                val currentScore = prefs.getInt(KEY_FOCUS_SCORE, 100)
                                prefs.edit()
                                    .putInt("session_solved_$blockedPkg", 0)
                                    .putInt(KEY_FOCUS_SCORE, currentScore + 10)
                                    .putString("return_to_package", blockedPkg)
                                    .apply()

                                finish()
                            },
                            onUnlockedViaCooldown = {
                                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                                val currentScore = prefs.getInt(KEY_FOCUS_SCORE, 100)
                                val currentAlerts = prefs.getInt(KEY_ALERTS_SENT_COUNT, 0)
                                prefs.edit()
                                    .putInt("session_solved_$blockedPkg", 3)
                                    .putInt(KEY_FOCUS_SCORE, maxOf(0, currentScore - 15))
                                    .putInt(KEY_ALERTS_SENT_COUNT, currentAlerts + 1)
                                    .putString("return_to_package", blockedPkg)
                                    .apply()

                                finish()
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }

    private fun resolveAppName(packageName: String): String {
        if (packageName.isBlank() || packageName == "Distracting App") {
            return packageName
        }
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }
}

@Composable
private fun SilentRoomAnimatedBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "silentroom_ambient")

    val topAuraScale by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "top_aura_scale"
    )

    val bottomAuraAlpha by infiniteTransition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.34f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bottom_aura_alpha"
    )

    val backgroundGradient = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF060A13),
            Color(0xFF0C1526),
            Color(0xFF050810)
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundGradient)
    ) {
        Box(
            modifier = Modifier
                .size(280.dp)
                .offset(x = (-70).dp, y = (-50).dp)
                .scale(topAuraScale)
                .alpha(0.24f)
                .blur(75.dp)
                .background(Color(0xFF38BDF8), CircleShape)
        )

        Box(
            modifier = Modifier
                .size(320.dp)
                .align(Alignment.BottomEnd)
                .offset(x = 80.dp, y = 70.dp)
                .alpha(bottomAuraAlpha)
                .blur(85.dp)
                .background(Color(0xFF6366F1), CircleShape)
        )

        Box(modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}

private fun generateRandomMathChallenge(): BrainChallenge {
    val operationType = Random.nextInt(0, 3)

    val (questionText, answer) = when (operationType) {
        0 -> {
            val a = Random.nextInt(12, 49)
            val b = Random.nextInt(8, 35)
            "$a + $b = ?" to (a + b)
        }
        1 -> {
            val a = Random.nextInt(15, 55)
            val b = Random.nextInt(8, 35)
            val maxVal = maxOf(a, b)
            val minVal = minOf(a, b)
            "$maxVal - $minVal = ?" to (maxVal - minVal)
        }
        else -> {
            val a = Random.nextInt(3, 13)
            val b = Random.nextInt(3, 11)
            "$a × $b = ?" to (a * b)
        }
    }

    val wrongSet = linkedSetOf<Int>()
    while (wrongSet.size < 2) {
        val offset = Random.nextInt(-9, 10)
        val candidate = answer + offset
        if (offset != 0 && candidate >= 0) {
            wrongSet.add(candidate)
        }
    }

    val options = (listOf(answer.toString()) + wrongSet.map { it.toString() }).shuffled()

    return BrainChallenge(
        category = "Quick Math",
        question = questionText,
        options = options,
        correctAnswer = answer.toString()
    )
}

private fun getFocusChallenges(): List<BrainChallenge> = listOf(
    BrainChallenge(
        category = "Focus Check",
        question = "Kya aapko abhi yeh app chalana sach mein zaroori hai?",
        options = listOf("Haan, zaroori kaam hai", "Nahi, timepass ho raha hai", "Bas aadat se khul gaya"),
        correctAnswer = "Haan, zaroori kaam hai"
    ),
    BrainChallenge(
        category = "Focus Check",
        question = "Aapka agla main goal ya kaam kya hai?",
        options = listOf("Apne kaam/padhai par wapas jana", "Bas thoda aur scroll karna", "Baad mein dekh lenge"),
        correctAnswer = "Apne kaam/padhai par wapas jana"
    ),
    BrainChallenge(
        category = "Focus Check",
        question = "5 minute ka focus rule kya kehta hai?",
        options = listOf("Pehle zaroori task poora karein", "Distracting app khule rehne dein", "Notification check karte rahein"),
        correctAnswer = "Pehle zaroori task poora karein"
    )
)

private fun getCodingChallenges(): List<BrainChallenge> = listOf(
    BrainChallenge(
        category = "Coding / DSA",
        question = "Binary Search ka average aur worst-case time complexity kya hota hai?",
        options = listOf("O(log n)", "O(n)", "O(1)"),
        correctAnswer = "O(log n)"
    ),
    BrainChallenge(
        category = "Coding / DSA",
        question = "Stack kis order mein elements ko handle karta hai?",
        options = listOf("LIFO (Last In, First Out)", "FIFO (First In, First Out)", "Random Order"),
        correctAnswer = "LIFO (Last In, First Out)"
    ),
    BrainChallenge(
        category = "Coding / DSA",
        question = "Queue kis principle par kaam karti hai?",
        options = listOf("FIFO (First In, First Out)", "LIFO (Last In, First Out)", "Priority Only"),
        correctAnswer = "FIFO (First In, First Out)"
    ),
    BrainChallenge(
        category = "Coding / DSA",
        question = "Array mein index se element access karne ki time complexity kya hai?",
        options = listOf("O(1)", "O(n)", "O(n log n)"),
        correctAnswer = "O(1)"
    )
)

private fun pickNextChallenge(): BrainChallenge {
    return generateRandomMathChallenge()
}

@Composable
fun LockChallengeScreen(
    blockedAppName: String,
    blockedPackage: String,
    onCompletedThreeQuestions: () -> Unit,
    onUnlockedViaCooldown: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val totalRequired = 3
    var solvedInCurrentSession by remember(blockedPackage) { mutableStateOf(0) }
    var currentChallenge by remember(blockedPackage) { mutableStateOf(pickNextChallenge()) }
    var feedback by remember {
        mutableStateOf("Sawal 1 / $totalRequired — Unlock karne ke liye sahi jawab chunein.")
    }

    var cooldownActive by remember(blockedPackage) { mutableStateOf(false) }
    var secondsLeft by remember(blockedPackage) { mutableStateOf(30) }

    var isErrorShake by remember { mutableStateOf(false) }
    var cardVisible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        cardVisible = true
    }

    LaunchedEffect(cooldownActive, secondsLeft, blockedPackage) {
        if (cooldownActive && secondsLeft > 0) {
            delay(1000L)
            secondsLeft -= 1
        }
    }

    val shakeOffset by animateFloatAsState(
        targetValue = if (isErrorShake) 1f else 0f,
        animationSpec = if (isErrorShake) {
            keyframes {
                durationMillis = 360
                0f at 0
                (-14f) at 60
                14f at 120
                (-10f) at 180
                10f at 240
                (-5f) at 300
                0f at 360
            }
        } else {
            tween(150)
        },
        finishedListener = {
            if (isErrorShake) isErrorShake = false
        },
        label = "wrong_answer_shake"
    )

    val cardScale by animateFloatAsState(
        targetValue = if (cardVisible) 1f else 0.96f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "lock_card_entrance"
    )

    val pulseTransition = rememberInfiniteTransition(label = "focus_badge_pulse")
    val badgePulse by pulseTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "badge_scale"
    )

    val alertMessage = "Raushan ne apna focus streak tod kar $blockedAppName khola!"

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(shakeOffset.roundToInt(), 0) }
                .scale(cardScale),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xCC111827),
            border = BorderStroke(
                width = 1.dp,
                color = if (isErrorShake) Color(0xFFF87171) else Color(0x3338BDF8)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .scale(badgePulse)
                            .background(
                                color = if (isErrorShake) Color(0xFFF87171) else Color(0xFF38BDF8),
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = "SilentRoom Focus Lock",
                        color = Color(0xFFF8FAFC),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.headlineSmall
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "$blockedAppName ($blockedPackage) • Progress: $solvedInCurrentSession / $totalRequired",
                    color = Color(0xFF94A3B8),
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(modifier = Modifier.height(16.dp))

                AnimatedContent(
                    targetState = currentChallenge,
                    transitionSpec = {
                        (fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 8 })
                            .togetherWith(fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 8 })
                    },
                    label = "challenge_transition"
                ) { challenge ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = challenge.category,
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = challenge.question,
                            color = Color(0xFFF8FAFC),
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleLarge
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = feedback,
                            color = if (isErrorShake) Color(0xFFFCA5A5) else Color(0xFFCBD5E1),
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        challenge.options.forEachIndexed { index, option ->
                            val onOptionClick = {
                                if (option == challenge.correctAnswer) {
                                    isErrorShake = false
                                    val nextSolved = solvedInCurrentSession + 1
                                    solvedInCurrentSession = nextSolved

                                    if (nextSolved >= totalRequired) {
                                        onCompletedThreeQuestions()
                                    } else {
                                        feedback = "Sahi! Ab Sawal ${nextSolved + 1} / $totalRequired ka jawab dein."
                                        currentChallenge = pickNextChallenge()
                                    }
                                } else {
                                    isErrorShake = true
                                    feedback = "Galat jawab! Phir se dhyan se sochein."
                                }
                            }

                            if (index == 0) {
                                Button(
                                    onClick = onOptionClick,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF0284C7),
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(option)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onOptionClick,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, Color(0x4494A3B8)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = option,
                                        color = Color(0xFFE2E8F0)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (!cooldownActive) {
                    OutlinedButton(
                        onClick = {
                            cooldownActive = true
                            secondsLeft = 30
                            feedback = "30-second friction shuru: Kya ye sach mein zaroori hai?"
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0x4494A3B8)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Start 30s Cooldown Instead",
                            color = Color(0xFFE2E8F0)
                        )
                    }
                } else if (secondsLeft > 0) {
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Wait ${secondsLeft}s — Kya ye sach mein zaroori hai?")
                    }
                } else {
                    Button(
                        onClick = { onUnlockedViaCooldown() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF0284C7),
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cooldown Complete — Unlock App (-15 Score)")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, alertMessage)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Send Accountability Alert"))
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0x4494A3B8)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Alert Partner (Share)",
                        color = Color(0xFFE2E8F0)
                    )
                }
            }
        }
    }
}