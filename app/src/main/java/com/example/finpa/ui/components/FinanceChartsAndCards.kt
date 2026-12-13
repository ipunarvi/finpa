package com.example.finpa.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.finpa.data.local.CategorySpendProjection
import com.example.finpa.data.local.MonthlyTotalProjection
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack
import com.example.finpa.ui.theme.CreditGreen
import com.example.finpa.ui.theme.DebitRed
import com.example.finpa.ui.theme.WarningAmber
import kotlin.math.abs

fun categoryVector(iconName: String): ImageVector = when (iconName) {
    "restaurant" -> Icons.Filled.Restaurant
    "local_grocery_store" -> Icons.Filled.LocalGroceryStore
    "shopping_bag" -> Icons.Filled.ShoppingBag
    "flight" -> Icons.Filled.Flight
    "local_gas_station" -> Icons.Filled.LocalGasStation
    "bolt" -> Icons.Filled.Bolt
    "subscriptions" -> Icons.Filled.Subscriptions
    "movie" -> Icons.Filled.Movie
    "medical_services" -> Icons.Filled.MedicalServices
    "home" -> Icons.Filled.Home
    "account_balance" -> Icons.Filled.AccountBalance
    "swap_horiz" -> Icons.Filled.SwapHoriz
    "trending_up" -> Icons.AutoMirrored.Filled.TrendingUp
    "label" -> Icons.AutoMirrored.Filled.Label
    else -> Icons.Filled.Category
}

@Composable
fun DueCountdownBadge(
    dueDateMillis: Long,
    isPaid: Boolean,
    modifier: Modifier = Modifier
) {
    val (label, tint, bgAlpha, icon) = when {
        isPaid -> Quad("Paid", CreditGreen, 0.16f, Icons.Filled.CheckCircle)
        dueDateMillis <= 0L -> Quad("Due date --", MaterialTheme.colorScheme.onSurfaceVariant, 0.12f, Icons.Filled.Schedule)
        else -> {
            val days = FinanceFormatter.daysUntil(dueDateMillis) ?: 99L
            when {
                days < 0L -> Quad("Overdue ${abs(days)}d", DebitRed, 0.15f, Icons.Filled.Warning)
                days == 0L -> Quad("Due today", DebitRed, 0.15f, Icons.Filled.Warning)
                days <= 5L -> Quad("Due in ${days}d", WarningAmber, 0.16f, Icons.Filled.Schedule)
                else -> Quad("Due in ${days}d", MaterialTheme.colorScheme.primary, 0.13f, Icons.Filled.Schedule)
            }
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = tint.copy(alpha = bgAlpha)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun ReconciliationBadge(
    status: ReconciliationStatus,
    deltaPaise: Long,
    modifier: Modifier = Modifier
) {
    val (label, tint, icon) = when (status) {
        ReconciliationStatus.MATCHED -> Triple("Verified", CreditGreen, Icons.Filled.Verified)
        ReconciliationStatus.MINOR_DIFF -> Triple("Diff ${FinanceFormatter.formatInr(abs(deltaPaise))}", WarningAmber, Icons.Filled.Info)
        ReconciliationStatus.MISMATCH -> Triple("Review Δ ${FinanceFormatter.formatInr(abs(deltaPaise))}", DebitRed, Icons.Filled.Warning)
        ReconciliationStatus.UNVERIFIED -> Triple("Summary", MaterialTheme.colorScheme.onSurfaceVariant, Icons.Filled.Info)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = tint.copy(alpha = 0.13f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun BillPaymentProgressBar(
    totalDuePaise: Long,
    paidDuePaise: Long,
    labelColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    trackColor: Color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f),
    fillColor: Color = CreditGreen,
    modifier: Modifier = Modifier
) {
    if (totalDuePaise <= 0L) return
    val remainingPaise = (totalDuePaise - paidDuePaise).coerceAtLeast(0L)
    val rawFraction = (paidDuePaise.toFloat() / totalDuePaise.toFloat()).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = rawFraction,
        animationSpec = tween(durationMillis = 450),
        label = "paid_progress"
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Paid ${FinanceFormatter.formatInr(paidDuePaise)}",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor.copy(alpha = 0.88f),
                fontWeight = FontWeight.Medium
            )
            Text(
                text = if (remainingPaise == 0L) "All bills settled" else "${FinanceFormatter.formatInr(remainingPaise)} remaining",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                fontWeight = FontWeight.SemiBold
            )
        }
        LinearProgressIndicator(
            progress = { animatedFraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = fillColor,
            trackColor = trackColor
        )
    }
}

@Composable
fun MonthSelectorBar(
    selectedMonth: String,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onPreviousMonth) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
            }
            Text(
                text = FinanceFormatter.formatMonthDisplay(selectedMonth),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = onNextMonth) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
            }
        }
    }
}

@Composable
fun CategoryDonutChart(
    categories: List<CategorySpendProjection>,
    centerLabel: String,
    centerAmountPaise: Long? = null,
    modifier: Modifier = Modifier
) {
    val categorySum = categories.sumOf { it.totalPaise }
    val total = categorySum.coerceAtLeast(1L)
    val displayTotal = centerAmountPaise ?: categorySum
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Box(
        modifier = modifier.size(164.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(152.dp)) {
            val strokeWidth = 22.dp.toPx()
            val diameter = size.minDimension - strokeWidth
            val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
            val arcSize = Size(diameter, diameter)

            if (categories.isEmpty()) {
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth)
                )
            } else {
                var startAngle = -90f
                categories.forEach { slice ->
                    val sweep = (slice.totalPaise.toFloat() / total.toFloat()) * 360f
                    if (sweep > 0.5f) {
                        drawArc(
                            color = Color(slice.colorHex),
                            startAngle = startAngle,
                            sweepAngle = (sweep - 1.5f).coerceAtLeast(1f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                        )
                        startAngle += sweep
                    }
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (categories.isEmpty() && centerAmountPaise == null) "₹0" else FinanceFormatter.formatInr(displayTotal),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun CategoryBreakdownList(
    categories: List<CategorySpendProjection>,
    selectedCategoryId: Long? = null,
    onCategoryClick: ((Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val total = categories.sumOf { it.totalPaise }.coerceAtLeast(1L)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        categories.forEach { item ->
            val pct = ((item.totalPaise * 100.0) / total).toInt().coerceIn(0, 100)
            val isSelected = selectedCategoryId == item.categoryId
            val color = Color(item.colorHex)
            val animatedRatio by animateFloatAsState(
                targetValue = (item.totalPaise.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = 380),
                label = "cat_progress_${item.categoryId}"
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .let { m ->
                        if (onCategoryClick != null) m.clickable { onCategoryClick(item.categoryId) } else m
                    },
                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else Color.Transparent
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(color.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = categoryVector(item.iconName),
                                contentDescription = item.categoryName,
                                tint = color,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.categoryName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${item.txCount} txns • $pct%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = FinanceFormatter.formatInr(item.totalPaise),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    LinearProgressIndicator(
                        progress = { animatedRatio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = color,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun MonthlyTrendBarChart(
    items: List<MonthlyTotalProjection>,
    selectedMonth: String,
    onMonthTap: (String) -> Unit,
    title: String = "Month-wise Spend Trend",
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val maxVal = items.maxOf { it.totalPaise }.coerceAtLeast(1L)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                items.forEach { entry ->
                    val fraction = (entry.totalPaise.toFloat() / maxVal.toFloat()).coerceIn(0.08f, 1f)
                    val isSelected = entry.statementMonth == selectedMonth
                    val barColor = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onMonthTap(entry.statementMonth) }
                            .padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(
                            text = compactInr(entry.totalPaise),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(26.dp)
                                .height((76f * fraction).dp)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(barColor)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = FinanceFormatter.formatMonthDisplay(entry.statementMonth).take(3),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

private fun compactInr(paise: Long): String {
    val rupees = paise / 100.0
    return when {
        rupees >= 100_000 -> "₹%.1fL".format(rupees / 100_000.0)
        rupees >= 1_000 -> "₹%.1fk".format(rupees / 1_000.0)
        else -> "₹${rupees.toInt()}"
    }
}

@Composable
fun TransactionRowItem(
    tx: TransactionWithDetails,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val catColor = Color(tx.categoryColorHex)
    val isCredit = tx.direction == TransactionDirection.CREDIT
    val isUnbilledCcSms = tx.track == TransactionTrack.CREDIT_CARD && tx.source == TransactionSource.SMS

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(catColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = categoryVector(tx.categoryIconName),
                    contentDescription = tx.categoryName,
                    tint = catColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tx.merchantNormalized,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val subtitle = buildString {
                    append(FinanceFormatter.formatShortDate(tx.transactionDateMillis))
                    append(" • ")
                    append(tx.categoryName)
                    val sourceLabel = tx.cardName?.takeIf { it.isNotBlank() }
                        ?: listOfNotNull(
                            tx.bankName.takeIf { it.isNotBlank() },
                            tx.accountLast4.takeIf { it.isNotBlank() }?.let { "••$it" }
                        ).joinToString(" ")
                    if (sourceLabel.isNotBlank()) {
                        append(" • ")
                        append(sourceLabel)
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isUnbilledCcSms) {
                        SmallTag(
                            text = "Unbilled SMS",
                            containerColor = WarningAmber.copy(alpha = 0.16f),
                            contentColor = WarningAmber
                        )
                    } else {
                        SmallTag(text = tx.paymentMode.displayName)
                    }
                    SmallTag(text = tx.expenseType.displayName)
                    if (tx.notes.isNotBlank()) {
                        SmallTag(
                            text = tx.notes,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = FinanceFormatter.formatInr(tx.amountPaise, showSign = true, isCredit = isCredit),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = if (isCredit) CreditGreen else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun SmallTag(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
