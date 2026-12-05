package com.huaweitv.solar.ui.screens

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huaweitv.solar.R
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import com.huaweitv.solar.data.model.WallboxStatus
import com.huaweitv.solar.ui.components.CoffeePromptDialog
import com.huaweitv.solar.ui.components.DailyYieldCard
import com.huaweitv.solar.ui.components.EnergyFlowDiagram
import com.huaweitv.solar.ui.components.FocusableTvCard
import com.huaweitv.solar.ui.components.PowerGuardBanner
import com.huaweitv.solar.ui.components.StatusBar
import com.huaweitv.solar.ui.theme.BatteryGreen
import com.huaweitv.solar.ui.theme.BatteryGreenGlow
import com.huaweitv.solar.ui.theme.DarkBg
import com.huaweitv.solar.ui.theme.DarkCardBorder
import com.huaweitv.solar.ui.theme.DarkSurface
import com.huaweitv.solar.ui.theme.GridRed
import com.huaweitv.solar.ui.theme.HouseBlue
import com.huaweitv.solar.ui.theme.HouseBlueGlow
import com.huaweitv.solar.ui.theme.LocalTvTypography
import com.huaweitv.solar.ui.theme.TextMuted
import com.huaweitv.solar.ui.theme.TextPrimary
import com.huaweitv.solar.ui.theme.TextSecondary
import com.huaweitv.solar.ui.viewmodel.SolarUiState

/**
 * Main Dashboard Screen.
 * Adapts between 16:9 Android TV (zero-scroll 10-foot experience)
 * and Smartphones (fully scrollable, responsive in both Portrait and Landscape).
 */
@Composable
fun DashboardScreen(
    uiState: SolarUiState,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onSaveSettings: (com.huaweitv.solar.data.model.AppSettings) -> Unit,
    onMuteAlarm: () -> Unit = {},
    onResetShellyShed: () -> Unit = {},
    onTestPowerAlarm: (Double) -> Unit = {},
    onTestShellyOff: suspend (String, Int, com.huaweitv.solar.data.model.ShellyGen) -> Result<Unit> = { _, _, _ -> Result.success(Unit) },
    onOpenCoffeePayPal: () -> Unit = {},
    onSnoozeCoffeePrompt: () -> Unit = {},
    onConfirmCoffeeDismissForever: () -> Unit = {},
    onCoffeeThankYouFinished: () -> Unit = {}
) {
    val typography = LocalTvTypography.current
    val solarData = uiState.solarData

    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp
    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    val context = LocalContext.current
    val isTv = remember(context) {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val hasTouch = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        (isTvMode || hasLeanback) && !hasTouch
    }

    // Identify if the device is a smartphone / small screen needing compact layout & scroll
    val isCompact = !isTv || screenHeightDp < 520 || screenWidthDp < 700 || isPortrait
    val showWallbox = uiState.settings.inverterBrand == InverterBrand.HUAWEI && uiState.settings.hasSmartGuard

    // Background gradient
    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(
            DarkBg,
            DarkSurface.copy(alpha = 0.8f),
            DarkBg
        )
    )

    // Autonomy calculation
    val isSelfSufficient = solarData.gridPowerW >= 0 || (solarData.pvPowerW + kotlin.math.abs(solarData.batteryPowerW.coerceAtMost(0))) >= solarData.houseConsumptionW
    val autonomyPercentage = if (solarData.houseConsumptionW > 0) {
        val coveredByLocal = (solarData.houseConsumptionW - (-solarData.gridPowerW.coerceAtMost(0))).coerceAtLeast(0)
        ((coveredByLocal.toDouble() / solarData.houseConsumptionW) * 100).toInt().coerceIn(0, 100)
    } else 100

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
    ) {
        if (!isCompact) {
            // ===============================================
            // --- ANDROID TV MODE (Original 10-foot 16:9) ---
            // ===============================================
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 12.dp, horizontal = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // 1. Top Status Bar
                StatusBar(
                    connectionState = uiState.connectionState,
                    lastUpdatedTimestamp = solarData.timestamp,
                    inverterSubtitle = uiState.settings.inverterBrand.subtitle,
                    isCompact = false,
                    isPortrait = false,
                    onOpenSettings = onOpenSettings
                )

                if (uiState.powerGuardState.shouldShowBanner) {
                    PowerGuardBanner(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                        state = uiState.powerGuardState,
                        alarmSoundEnabled = uiState.settings.meterAlarmSoundEnabled,
                        isCompact = false,
                        onMuteAlarm = onMuteAlarm,
                        onResetShellyShed = onResetShellyShed
                    )
                }

                // 2. Middle: Animated Energy Flow Diagram
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    EnergyFlowDiagram(
                        modifier = Modifier.fillMaxWidth(),
                        solarData = solarData,
                        isCompact = false,
                        isPortrait = false
                    )
                }

                // 3. Bottom Row: Daily Yield, Energy Autonomy & optional SmartGuard Wallbox Cards
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max)
                        .padding(horizontal = 24.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (showWallbox) 16.dp else 24.dp)
                ) {
                    DailyYieldCard(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        dailyYieldKWh = solarData.dailyYieldKWh,
                        subtitle = stringResource(id = R.string.daily_yield_subtitle),
                        isCompact = false,
                        onClick = onOpenSettings
                    )

                    AutonomyCard(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        isSelfSufficient = isSelfSufficient,
                        autonomyPercentage = autonomyPercentage,
                        isCompact = false,
                        onClick = onOpenSettings
                    )

                    if (showWallbox) {
                        WallboxCard(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            solarData = solarData,
                            isCompact = false,
                            onClick = onOpenSettings
                        )
                    }
                }
            }
        } else {
            // =============================================================
            // --- SMARTPHONE MODE (Fully Responsive & Smooth Scrolling) ---
            // =============================================================
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Status Bar
                StatusBar(
                    connectionState = uiState.connectionState,
                    lastUpdatedTimestamp = solarData.timestamp,
                    inverterSubtitle = uiState.settings.inverterBrand.subtitle,
                    isCompact = true,
                    isPortrait = isPortrait,
                    onOpenSettings = onOpenSettings
                )

                if (uiState.powerGuardState.shouldShowBanner) {
                    PowerGuardBanner(
                        state = uiState.powerGuardState,
                        alarmSoundEnabled = uiState.settings.meterAlarmSoundEnabled,
                        isCompact = true,
                        onMuteAlarm = onMuteAlarm,
                        onResetShellyShed = onResetShellyShed
                    )
                }

                // 2. Animated Energy Flow Diagram
                EnergyFlowDiagram(
                    modifier = Modifier.fillMaxWidth(),
                    solarData = solarData,
                    isCompact = true,
                    isPortrait = isPortrait
                )

                // 3. Bottom Cards (Stacked in Portrait, Side-by-Side in Landscape)
                if (isPortrait) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DailyYieldCard(
                            modifier = Modifier.fillMaxWidth(),
                            dailyYieldKWh = solarData.dailyYieldKWh,
                            subtitle = stringResource(id = R.string.daily_yield_subtitle_compact),
                            isCompact = true,
                            onClick = onOpenSettings
                        )

                        AutonomyCard(
                            modifier = Modifier.fillMaxWidth(),
                            isSelfSufficient = isSelfSufficient,
                            autonomyPercentage = autonomyPercentage,
                            isCompact = true,
                            onClick = onOpenSettings
                        )

                        if (showWallbox) {
                            WallboxCard(
                                modifier = Modifier.fillMaxWidth(),
                                solarData = solarData,
                                isCompact = true,
                                onClick = onOpenSettings
                            )
                        }
                    }
                } else {
                    // Landscape Phone: Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DailyYieldCard(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            dailyYieldKWh = solarData.dailyYieldKWh,
                            subtitle = stringResource(id = R.string.daily_yield_subtitle_compact),
                            isCompact = true,
                            onClick = onOpenSettings
                        )

                        AutonomyCard(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            isSelfSufficient = isSelfSufficient,
                            autonomyPercentage = autonomyPercentage,
                            isCompact = true,
                            onClick = onOpenSettings
                        )

                        if (showWallbox) {
                            WallboxCard(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                solarData = solarData,
                                isCompact = true,
                                onClick = onOpenSettings
                            )
                        }
                    }
                }
            }
        }

        // Settings Dialog Overlay
        if (uiState.isSettingsOpen) {
            SettingsDialog(
                currentSettings = uiState.settings,
                onSave = onSaveSettings,
                onDismiss = onCloseSettings,
                onTestPowerAlarm = onTestPowerAlarm,
                onTestShellyOff = onTestShellyOff
            )
        } else if (uiState.isCoffeePromptOpen) {
            CoffeePromptDialog(
                onOpenPayPal = onOpenCoffeePayPal,
                onSnoozeClose = onSnoozeCoffeePrompt,
                onConfirmDismissForever = onConfirmCoffeeDismissForever,
                onThankYouFinished = onCoffeeThankYouFinished
            )
        }
    }
}

@Composable
private fun AutonomyCard(
    modifier: Modifier = Modifier,
    isSelfSufficient: Boolean,
    autonomyPercentage: Int,
    isCompact: Boolean,
    onClick: () -> Unit
) {
    val typography = LocalTvTypography.current
    val hPadding = if (isCompact) 14.dp else 22.dp
    val vPadding = if (isCompact) 10.dp else 14.dp
    val badgeSize = if (isCompact) 32.dp else 46.dp
    val iconSize = if (isCompact) 18.dp else 26.dp
    val titleSize = if (isCompact) 11.sp else 14.sp
    val subtitleSize = if (isCompact) 10.sp else 12.sp
    val valueSize = if (isCompact) 22.sp else 32.sp

    FocusableTvCard(
        modifier = modifier,
        focusedBorderColor = BatteryGreen,
        unfocusedBorderColor = DarkCardBorder,
        onClick = onClick
    ) { isFocused ->
        Row(
            modifier = Modifier
                .padding(horizontal = hPadding, vertical = vPadding)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Box(
                    modifier = Modifier
                        .size(badgeSize)
                        .clip(CircleShape)
                        .background(BatteryGreenGlow),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_battery),
                        contentDescription = null,
                        tint = BatteryGreen,
                        modifier = Modifier.size(iconSize)
                    )
                }

                Spacer(modifier = Modifier.width(if (isCompact) 10.dp else 16.dp))

                Column {
                    Text(
                        text = stringResource(id = if (isCompact) R.string.autonomy_title_compact else R.string.autonomy_title),
                        style = typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (isFocused) TextPrimary else TextSecondary,
                            fontSize = titleSize,
                            letterSpacing = if (isCompact) 0.5.sp else 1.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isSelfSufficient) {
                            stringResource(id = if (isCompact) R.string.autonomy_subtitle_100_compact else R.string.autonomy_subtitle_100)
                        } else {
                            stringResource(id = if (isCompact) R.string.autonomy_subtitle_partial_compact else R.string.autonomy_subtitle_partial)
                        },
                        style = typography.bodyMedium.copy(
                            color = TextMuted,
                            fontSize = subtitleSize
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = "$autonomyPercentage%",
                style = typography.displayMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    color = if (autonomyPercentage > 80) BatteryGreen else TextPrimary,
                    fontSize = valueSize
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun WallboxCard(
    modifier: Modifier = Modifier,
    solarData: SolarTelemetry,
    isCompact: Boolean,
    onClick: () -> Unit
) {
    val typography = LocalTvTypography.current
    val hPadding = if (isCompact) 14.dp else 22.dp
    val vPadding = if (isCompact) 10.dp else 14.dp
    val badgeSize = if (isCompact) 32.dp else 46.dp
    val iconSize = if (isCompact) 18.dp else 26.dp
    val titleSize = if (isCompact) 11.sp else 14.sp
    val subtitleSize = if (isCompact) 10.sp else 12.sp
    val valueSize = if (isCompact) 22.sp else 32.sp

    val statusEnum = solarData.wallboxStatusEnum
    val isCharging = solarData.hasWallbox && statusEnum == WallboxStatus.CHARGING
    val accentColor = when {
        !solarData.hasWallbox -> HouseBlue
        statusEnum == WallboxStatus.CHARGING -> BatteryGreen
        statusEnum == WallboxStatus.FAULT -> GridRed
        else -> HouseBlue
    }
    val badgeBg = if (isCharging) BatteryGreenGlow else HouseBlueGlow

    val statusText = if (!solarData.hasWallbox) {
        stringResource(id = R.string.wallbox_status_offline)
    } else {
        val stateLabel = when (statusEnum) {
            WallboxStatus.CHARGING -> stringResource(id = R.string.wallbox_status_charging)
            WallboxStatus.CONNECTED -> stringResource(id = R.string.wallbox_status_connected)
            WallboxStatus.PAUSED -> stringResource(id = R.string.wallbox_status_paused)
            WallboxStatus.FAULT -> stringResource(id = R.string.wallbox_status_fault)
            WallboxStatus.AVAILABLE -> stringResource(id = R.string.wallbox_status_available)
        }
        stringResource(id = R.string.wallbox_subtitle_format, stateLabel, solarData.formattedWallboxSession)
    }

    FocusableTvCard(
        modifier = modifier,
        focusedBorderColor = accentColor,
        unfocusedBorderColor = DarkCardBorder,
        onClick = onClick
    ) { isFocused ->
        Row(
            modifier = Modifier
                .padding(horizontal = hPadding, vertical = vPadding)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Box(
                    modifier = Modifier
                        .size(badgeSize)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_wallbox),
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(iconSize)
                    )
                }

                Spacer(modifier = Modifier.width(if (isCompact) 10.dp else 16.dp))

                Column {
                    Text(
                        text = stringResource(id = R.string.wallbox_title),
                        style = typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (isFocused) TextPrimary else TextSecondary,
                            fontSize = titleSize,
                            letterSpacing = if (isCompact) 0.5.sp else 1.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        style = typography.bodyMedium.copy(
                            color = TextMuted,
                            fontSize = subtitleSize
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = solarData.formattedWallboxPower,
                style = typography.displayMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isCharging) BatteryGreen else TextPrimary,
                    fontSize = valueSize
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
