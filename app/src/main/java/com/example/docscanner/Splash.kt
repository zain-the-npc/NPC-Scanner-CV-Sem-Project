package com.example.docscanner

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.docscanner.ui.theme.NpcCream
import com.example.docscanner.ui.theme.NpcInk
import com.example.docscanner.ui.theme.NpcYellow
import kotlinx.coroutines.delay

/** Shows the logo for ~1.3 s, fades out, then shows the real app. Runs once per launch. */
@Composable
fun SplashGate(content: @Composable () -> Unit) {
    var showSplash by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (showSplash) {
            delay(1300)
            showSplash = false
        }
    }
    Box(Modifier.fillMaxSize().background(NpcInk)) {
        if (!showSplash) content()
        AnimatedVisibility(visible = showSplash, exit = fadeOut(tween(350))) {
            SplashContent()
        }
    }
}

@Composable
private fun SplashContent() {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val a by animateFloatAsState(
        if (started) 1f else 0f, tween(600, easing = FastOutSlowInEasing), label = "a"
    )
    val s by animateFloatAsState(
        if (started) 1f else 0.85f, tween(600, easing = FastOutSlowInEasing), label = "s"
    )
    Column(
        Modifier.fillMaxSize().background(NpcInk),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.logo_full),
            contentDescription = "NPC Scanner",
            modifier = Modifier.size(220.dp).scale(s).alpha(a)
        )
        Spacer(Modifier.height(20.dp))
        Text(
            "Scan. Read. Done.",
            color = NpcYellow,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.alpha(a)
        )
        Text(
            "Offline. Private. Urdu-ready.",
            color = NpcCream.copy(alpha = 0.6f),
            fontSize = 13.sp,
            modifier = Modifier.alpha(a)
        )
    }
}
