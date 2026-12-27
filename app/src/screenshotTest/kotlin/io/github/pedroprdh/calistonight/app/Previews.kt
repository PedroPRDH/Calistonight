// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

import android.content.res.Configuration.UI_MODE_NIGHT_NO
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import io.github.pedroprdh.calistonight.app.ui.CalistonightTheme
import io.github.pedroprdh.calistonight.app.ui.HostUi
import io.github.pedroprdh.calistonight.app.ui.Tab
import io.github.pedroprdh.calistonight.app.ui.UiActions
import io.github.pedroprdh.calistonight.app.ui.UiModel
import io.github.pedroprdh.calistonight.input.PictureMode
import io.github.pedroprdh.calistonight.remote.RemoteState
import io.github.pedroprdh.calistonight.service.Discovery
import io.github.pedroprdh.calistonight.service.HostState
import io.github.pedroprdh.calistonight.service.HostStatus
import io.github.pedroprdh.calistonight.service.PairedDevice
import io.github.pedroprdh.calistonight.service.StreamInfo
import io.github.pedroprdh.calistonight.service.PinPrompt
import io.github.pedroprdh.calistonight.service.VideoSettings

private const val TABLET = "spec:width=1280dp,height=853dp,dpi=160"
private const val TABLET_PORTRAIT = "spec:width=853dp,height=1280dp,dpi=160"
private const val PHONE = "spec:width=393dp,height=851dp,dpi=320"
private const val PHONE_SMALL = "spec:width=360dp,height=740dp,dpi=320"

private val stopped = UiModel(version = "0.2.135", batteryExempt = false, xiaomi = true)
private val ready = UiModel(
    status = HostStatus(
        state = HostState.RUNNING,
        hostName = "Xiaomi Pad 8",
        addresses = listOf("192.168.1.34"),
        discovery = Discovery.ANNOUNCED,
        captureAllowed = true,
        pairedDevices = listOf(PairedDevice("a1b2c3d4", "roth"), PairedDevice("9f8e7d6c", "roth")),
    ),
    remote = RemoteState.NOT_RUNNING,
    version = "0.2.135",
    update = UpdateState.Available(Release(136, "0.2.136", "")),
)

@Composable
private fun Shown(model: UiModel, tab: Tab = Tab.HOME) {
    CalistonightTheme { HostUi(model, UiActions(), tab) }
}

@PreviewTest
@Preview(name = "tablet-home-stopped", device = TABLET, locale = "es", uiMode = UI_MODE_NIGHT_YES, showSystemUi = false)
@Composable
fun TabletStopped() = Shown(stopped)

@PreviewTest
@Preview(name = "tablet-home-ready", device = TABLET, locale = "es", uiMode = UI_MODE_NIGHT_NO)
@Composable
fun TabletReady() = Shown(ready)

@PreviewTest
@Preview(name = "tablet-picture", device = TABLET, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun TabletPicture() = Shown(ready.copy(settings = VideoSettings(picture = PictureMode.RESIZE)), Tab.PICTURE)

@PreviewTest
@Preview(name = "tablet-system", device = TABLET_PORTRAIT, locale = "es", uiMode = UI_MODE_NIGHT_NO)
@Composable
fun TabletSystem() = Shown(ready.copy(batteryExempt = false, xiaomi = true), Tab.SYSTEM)

@PreviewTest
@Preview(name = "phone-home-stopped", device = PHONE, locale = "es", uiMode = UI_MODE_NIGHT_NO)
@Composable
fun PhoneStopped() = Shown(stopped)

@PreviewTest
@Preview(name = "phone-home-ready", device = PHONE, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhoneReady() = Shown(ready.copy(screenAspect = 2.22f))

@PreviewTest
@Preview(name = "phone-picture", device = PHONE_SMALL, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhonePicture() = Shown(ready.copy(screenAspect = 2.22f), Tab.PICTURE)

@PreviewTest
@Preview(name = "phone-picture-limits", device = "spec:width=360dp,height=1500dp,dpi=320", locale = "en", fontScale = 1.15f)
@Composable
fun PhonePictureTall() = Shown(ready.copy(screenAspect = 2.22f), Tab.PICTURE)

@PreviewTest
@Preview(name = "phone-system", device = PHONE, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhoneSystem() = Shown(ready.copy(batteryExempt = false, autoStart = true, canAddTile = true), Tab.SYSTEM)

@PreviewTest
@Preview(name = "phone-pin", device = PHONE, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhonePin() = Shown(ready.copy(status = ready.status.copy(pinPrompt = PinPrompt("PC-Living", "192.168.1.20"))))

@PreviewTest
@Preview(name = "phone-landscape", device = "spec:width=851dp,height=393dp,dpi=320", locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhoneLandscape() = Shown(ready.copy(screenAspect = 2.22f, update = UpdateState.UpToDate))

@PreviewTest
@Preview(name = "tablet-home-ready-dark", device = TABLET, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun TabletReadyDark() = Shown(ready)

private val streaming = ready.copy(
    status = ready.status.copy(
        streamingTo = "192.168.1.20",
        stream = StreamInfo(1920, 1080, false, 59, 18400, true, 90, 12, 1),
    ),
    settings = VideoSettings(showInfo = true),
    update = UpdateState.UpToDate,
    canAddTile = true,
)

@PreviewTest
@Preview(name = "phone-streaming", device = "spec:width=393dp,height=1200dp,dpi=320", locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhoneStreaming() = Shown(streaming)

@PreviewTest
@Preview(name = "tablet-streaming", device = TABLET, locale = "es", uiMode = UI_MODE_NIGHT_NO)
@Composable
fun TabletStreaming() = Shown(streaming)

@PreviewTest
@Preview(name = "phone-video-limits", device = "spec:width=393dp,height=1500dp,dpi=320", locale = "es", uiMode = UI_MODE_NIGHT_NO)
@Composable
fun PhoneLimits() = Shown(streaming.copy(settings = VideoSettings(hevc = true)), Tab.PICTURE)

@PreviewTest
@Preview(name = "tablet-system-tile", device = TABLET, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun TabletTile() = Shown(streaming, Tab.SYSTEM)

@PreviewTest
@Preview(name = "phone-codec-large-font", device = "spec:width=360dp,height=1700dp,dpi=320", locale = "es", fontScale = 1.3f, uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhoneCodec() = Shown(ready.copy(screenAspect = 2.22f), Tab.PICTURE)

private val hot = streaming.copy(status = streaming.status.copy(overheated = true))

@PreviewTest
@Preview(name = "phone-hot", device = "spec:width=393dp,height=1400dp,dpi=320", locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhoneHot() = Shown(hot)

@PreviewTest
@Preview(name = "tablet-hot", device = TABLET, locale = "es", uiMode = UI_MODE_NIGHT_NO)
@Composable
fun TabletHot() = Shown(hot)

private val news = ready.copy(
    update = UpdateState.Available(
        Release(
            141, "0.2.141", "",
            "Novedades\n\n• La tarjeta de actualización muestra qué cambió en la versión nueva.\n" +
                "• La app vuelve a buscar actualizaciones al abrirla, aunque el servidor lleve días encendido.\n\n" +
                "Corregido\n\n• Si el Wi-Fi fallaba durante una transmisión, el informe de diagnóstico se llenaba " +
                "con un mismo aviso y se perdía lo anterior.\n\nFalta probarlo en un equipo real.",
        ),
    ),
)

@PreviewTest
@Preview(name = "phone-news", device = PHONE, locale = "es", uiMode = UI_MODE_NIGHT_YES)
@Composable
fun PhoneNews() = Shown(news)

@PreviewTest
@Preview(name = "phone-news-system", device = "spec:width=393dp,height=1500dp,dpi=320", locale = "es", uiMode = UI_MODE_NIGHT_NO)
@Composable
fun PhoneNewsSystem() = Shown(news, Tab.SYSTEM)
