package gr.fuelsense.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun BrandLogoBadge(
    brand: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val norm = GeoMatchUtils.normalizeBrand(brand)
    val shape = RoundedCornerShape(10.dp)
    val scale = (size.value / 40f).coerceIn(0.75f, 1.4f)

    when (norm) {
        "AVIN" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF003B7A),
                border = BorderStroke(1.dp, Color(0x66FFFFFF))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Κόκκινη χαρακτηριστική λωρίδα βάσης AVIN
                        drawRect(
                            color = Color(0xFFE31E24),
                            topLeft = Offset(0f, this.size.height * 0.74f),
                            size = Size(this.size.width, this.size.height * 0.26f)
                        )
                        // Διακριτική φωτεινή διαγώνιος
                        val path = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(this.size.width * 0.55f, 0f)
                            lineTo(this.size.width * 0.25f, this.size.height * 0.74f)
                            lineTo(0f, this.size.height * 0.74f)
                            close()
                        }
                        drawPath(path, color = Color(0x22FFFFFF))
                    }
                    Text(
                        text = "AVIN",
                        color = Color.White,
                        fontSize = (11.5f * scale).sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(bottom = (4f * scale).dp)
                    )
                }
            }
        }

        "BP" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF007F2D),
                border = BorderStroke(1.dp, Color(0x88FFCC00))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = this.size.width / 2f
                        val cy = this.size.height * 0.44f
                        val outerR = this.size.minDimension * 0.34f
                        val midR = this.size.minDimension * 0.22f
                        val innerR = this.size.minDimension * 0.11f

                        // Ακτινωτό μοτίβο Helios (πράσινο / κιτρινοπράσινο / κίτρινο)
                        for (i in 0 until 12) {
                            val angle = Math.toRadians(i * 30.0)
                            val ex = cx + (outerR * cos(angle)).toFloat()
                            val ey = cy + (outerR * sin(angle)).toFloat()
                            drawLine(
                                color = Color(0xFF76C043),
                                start = Offset(cx, cy),
                                end = Offset(ex, ey),
                                strokeWidth = 3.2f * scale,
                                cap = StrokeCap.Round
                            )
                        }
                        drawCircle(color = Color(0xFFFFD100), radius = midR, center = Offset(cx, cy))
                        drawCircle(color = Color.White, radius = innerR, center = Offset(cx, cy))
                    }
                    Text(
                        text = "bp",
                        color = Color.White,
                        fontSize = (10.5f * scale).sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = (1.5f * scale).dp)
                    )
                }
            }
        }

        "SHELL" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFFFBCE07),
                border = BorderStroke(1.5.dp, Color(0xFFDD1D21))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = this.size.width / 2f
                        val baseY = this.size.height * 0.80f
                        val topR = this.size.minDimension * 0.40f
                        // Κέλυφος Shell (γεωμετρική βεντάλια σε κόκκινο)
                        val fanPath = Path().apply {
                            moveTo(cx - this.size.width * 0.16f, baseY)
                            lineTo(cx - topR, this.size.height * 0.44f)
                            quadraticBezierTo(cx, this.size.height * 0.08f, cx + topR, this.size.height * 0.44f)
                            lineTo(cx + this.size.width * 0.16f, baseY)
                            close()
                        }
                        drawPath(fanPath, color = Color(0xFFDD1D21), style = Stroke(width = 2.6f * scale))
                        for (deg in listOf(-40.0, -20.0, 0.0, 20.0, 40.0)) {
                            val rad = Math.toRadians(deg - 90.0)
                            val ex = cx + (topR * 0.88f * cos(rad)).toFloat()
                            val ey = baseY + (topR * 1.15f * sin(rad)).toFloat()
                            drawLine(
                                color = Color(0xFFDD1D21),
                                start = Offset(cx, baseY - 2f),
                                end = Offset(ex, ey),
                                strokeWidth = 1.6f * scale,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
        }

        "EKO" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF00338D),
                border = BorderStroke(1.dp, Color(0x66FFFFFF))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Κόκκινη & κίτρινη καμπύλη EKO
                        drawArc(
                            color = Color(0xFFE30613),
                            startAngle = 15f,
                            sweepAngle = 150f,
                            useCenter = false,
                            topLeft = Offset(this.size.width * 0.12f, this.size.height * 0.45f),
                            size = Size(this.size.width * 0.76f, this.size.height * 0.42f),
                            style = Stroke(width = 3.0f * scale, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = Color(0xFFFFD100),
                            startAngle = 25f,
                            sweepAngle = 130f,
                            useCenter = false,
                            topLeft = Offset(this.size.width * 0.18f, this.size.height * 0.56f),
                            size = Size(this.size.width * 0.64f, this.size.height * 0.30f),
                            style = Stroke(width = 2.2f * scale, cap = StrokeCap.Round)
                        )
                    }
                    Text(
                        text = "EKO",
                        color = Color.White,
                        fontSize = (12.5f * scale).sp,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(bottom = (4f * scale).dp)
                    )
                }
            }
        }

        "ELIN" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF004B87),
                border = BorderStroke(1.dp, Color(0x6600AEEF))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color(0xFF00AEEF),
                            topLeft = Offset(0f, this.size.height * 0.72f),
                            size = Size(this.size.width, this.size.height * 0.14f)
                        )
                        drawRect(
                            color = Color(0xFFFDB913),
                            topLeft = Offset(0f, this.size.height * 0.86f),
                            size = Size(this.size.width, this.size.height * 0.14f)
                        )
                    }
                    Text(
                        text = "ελίν",
                        color = Color.White,
                        fontSize = (12.5f * scale).sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(bottom = (4f * scale).dp)
                    )
                }
            }
        }

        "AEGEAN" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF002F6C),
                border = BorderStroke(1.dp, Color(0x66D52B1E))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val path = Path().apply {
                            moveTo(0f, this.size.height * 0.74f)
                            quadraticBezierTo(
                                this.size.width * 0.5f,
                                this.size.height * 0.58f,
                                this.size.width,
                                this.size.height * 0.74f
                            )
                            lineTo(this.size.width, this.size.height)
                            lineTo(0f, this.size.height)
                            close()
                        }
                        drawPath(path, color = Color(0xFFD52B1E))
                    }
                    Text(
                        text = "AEG",
                        color = Color.White,
                        fontSize = (11.5f * scale).sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(bottom = (4f * scale).dp)
                    )
                }
            }
        }

        "REVOIL" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF0A2A5E),
                border = BorderStroke(1.dp, Color(0x88F58220))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color(0xFFF58220),
                            topLeft = Offset(0f, 0f),
                            size = Size(this.size.width, this.size.height * 0.22f)
                        )
                    }
                    Text(
                        text = "REV",
                        color = Color.White,
                        fontSize = (11.5f * scale).sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(top = (4f * scale).dp)
                    )
                }
            }
        }

        "JETOIL" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFFC62828),
                border = BorderStroke(1.dp, Color(0x66FFFFFF))
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "JET",
                        color = Color.White,
                        fontSize = (12.5f * scale).sp,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic
                    )
                }
            }
        }

        "ETEKA" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF0054A6),
                border = BorderStroke(1.dp, Color(0x88E30613))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color(0xFFE30613),
                            topLeft = Offset(0f, this.size.height * 0.78f),
                            size = Size(this.size.width, this.size.height * 0.22f)
                        )
                    }
                    Text(
                        text = "ETK",
                        color = Color.White,
                        fontSize = (11f * scale).sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(bottom = (3f * scale).dp)
                    )
                }
            }
        }

        "CYCLON" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF002D62),
                border = BorderStroke(1.dp, Color(0x99FDB913))
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "CYC",
                        color = Color(0xFFFDB913),
                        fontSize = (11.5f * scale).sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        "KAOIL" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF1B5E20),
                border = BorderStroke(1.dp, Color(0x88FBC02D))
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "KAO",
                        color = Color(0xFFFBC02D),
                        fontSize = (11f * scale).sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        "SILK" -> {
            Surface(
                modifier = modifier.size(size),
                shape = shape,
                color = Color(0xFF880E4F),
                border = BorderStroke(1.dp, Color(0x88FFD54F))
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "SILK",
                        color = Color(0xFFFFD54F),
                        fontSize = (11f * scale).sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        else -> {
            val shortLabel = GeoMatchUtils.stripAccentsUpper(brand)
                .replace(Regex("""[^A-Z0-9Α-Ω]"""), "")
                .take(4)
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF24304A), Color(0xFF182236))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (shortLabel.length >= 2 && norm != "INDEPENDENT") {
                    Text(
                        text = shortLabel,
                        color = Color(0xFFCBD5E1),
                        fontSize = (10f * scale).sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.LocalGasStation,
                        contentDescription = null,
                        tint = Color(0xFF60A5FA),
                        modifier = Modifier.size((20f * scale).dp)
                    )
                }
            }
        }
    }
}
