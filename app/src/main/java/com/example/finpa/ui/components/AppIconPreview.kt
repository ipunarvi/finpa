package com.example.finpa.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.finpa.R
import com.example.finpa.ui.theme.FinpaTheme

/**
 * Android Studio Split/Design preview helper showing the real Adaptive & Monochrome
 * launcher vector drawables across Circle, Squircle, Teardrop, and Material You masks.
 */
@Composable
private fun AdaptiveIconSample(
    label: String,
    shape: Shape,
    monochrome: Boolean = false,
    monoBg: Color = Color(0xFFD3F4EA),
    monoTint: Color = Color(0xFF074A3E)
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(shape)
                .background(if (monochrome) monoBg else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            // Android Adaptive Icon masks crop the inner 72dp of the 108dp canvas (108 / 72 = 1.5x)
            if (monochrome) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_monochrome),
                    contentDescription = label,
                    colorFilter = ColorFilter.tint(monoTint),
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.5f)
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_background),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.5f)
                )
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = label,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.5f)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium
        )
    }
}

@Preview(name = "Finpa App Icon - Light", showBackground = true)
@Preview(name = "Finpa App Icon - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun FinpaAppIconShowcasePreview() {
    FinpaTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Finpa Adaptive Launcher Icon",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    AdaptiveIconSample(label = "Circle", shape = CircleShape)
                    AdaptiveIconSample(label = "Squircle", shape = RoundedCornerShape(24.dp))
                    AdaptiveIconSample(
                        label = "Teardrop",
                        shape = RoundedCornerShape(topStart = 42.dp, topEnd = 42.dp, bottomStart = 42.dp, bottomEnd = 10.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    AdaptiveIconSample(
                        label = "Themed Light",
                        shape = CircleShape,
                        monochrome = true,
                        monoBg = Color(0xFFD3F4EA),
                        monoTint = Color(0xFF074A3E)
                    )
                    AdaptiveIconSample(
                        label = "Themed Dark",
                        shape = CircleShape,
                        monochrome = true,
                        monoBg = Color(0xFF162622),
                        monoTint = Color(0xFF7EE5CE)
                    )
                }
            }
        }
    }
}
