package com.lovenote.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import com.lovenote.app.R

@Composable
fun OurVerseLogo(modifier: Modifier, description: String? = null, pulse: Float = 1f) {
    Box(modifier.clip(CircleShape)) {
        Image(
            painter = painterResource(R.drawable.ourverse_logo_bg),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
        )
        Image(
            painter = painterResource(R.drawable.ourverse_logo_fg),
            contentDescription = description,
            modifier = Modifier.matchParentSize().scale(1.4f * pulse),
        )
    }
}
