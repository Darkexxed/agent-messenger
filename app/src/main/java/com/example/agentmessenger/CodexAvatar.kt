package com.example.agentmessenger

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
fun CodexAvatar(size: Int, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.codex_contact),
        contentDescription = "Agent contact photo",
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size.dp).clip(CircleShape),
    )
}
