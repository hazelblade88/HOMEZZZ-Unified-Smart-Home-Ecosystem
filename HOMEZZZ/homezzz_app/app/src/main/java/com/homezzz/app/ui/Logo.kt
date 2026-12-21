package com.homezzz.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.homezzz.app.R

/**
 * The Homezzz wordmark (res/drawable/homezzz_logo.png, 900 x 210).
 * The artwork has navy letters, so in dark mode it sits on a small white card to stay readable.
 */
@Composable
fun HomezzzLogo(modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val logo: @Composable () -> Unit = {
        Image(
            painter = painterResource(R.drawable.homezzz_logo),
            contentDescription = "Homezzz",
            modifier = Modifier.height(34.dp).aspectRatio(900f / 210f)
        )
    }
    if (dark) {
        Box(
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) { logo() }
    } else {
        Box(modifier) { logo() }
    }
}
