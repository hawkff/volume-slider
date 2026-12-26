# Volume

[<img src="docs/badge-obtainium.png" alt="Get it on Obtainium"
height="48">][obtainium]

Adjust media volume without pressing the side keys. Open the slider from
Quick Settings or a home screen widget, or drag it at the edge of any app.

<img src="docs/screenshots/palettes.webp"
  alt="The Controls tab in Material You, AMOLED, Dracula, Nord and Ayu">

Volume needs Android 9 or later. It has no internet permission.

## Contents

- [Screens](#screens)
- [Controls](#controls)
- [Install](#install)
- [Set up](#set-up)
- [The pill](#the-pill)
- [Floating slider](#floating-slider)
- [Widgets](#widgets)
- [Quick Settings tiles](#quick-settings-tiles)
- [Settings](#settings)
- [Backup](#backup)
- [Permissions](#permissions)
- [Build](#build)
- [License](#license)

## Screens

<table>
  <tr>
    <td><img src="docs/screenshots/controls.webp" width="168"
      alt="Controls tab with the live pill and setup cards"></td>
    <td><img src="docs/screenshots/look.webp" width="168"
      alt="Look tab with orientation, bar and color choices"></td>
    <td><img src="docs/screenshots/panel.webp" width="168"
      alt="Volume panel open over the home screen"></td>
    <td><img src="docs/screenshots/home.webp" width="168"
      alt="Home screen with both widgets and the floating bar"></td>
    <td><img src="docs/screenshots/handle.webp" width="168"
      alt="Edge handle with its pill open"></td>
  </tr>
  <tr>
    <td align="center">Controls</td>
    <td align="center">Look</td>
    <td align="center">Panel</td>
    <td align="center">Widgets and floating bar</td>
    <td align="center">Edge handle</td>
  </tr>
</table>

## Controls

| Control | What it does |
| --- | --- |
| Quick Settings tile | Tap **Volume** to open the panel. Touch and hold it for Settings. |
| Widgets | A strip that shows the level and opens the panel, and a pill that also steps the volume. Lock screens with a widget picker take both. |
| Floating slider | An optional handle or bar over other apps. |

Opening any of them leaves the volume where it was. The tile and the widgets
work without overlay permission and without a background service.

## Install

Download the APK from the [latest release][releases]. To get updates through
[Obtainium](https://obtainium.imranr.dev), tap [Add Volume][obtainium] on
your Android device. Check that the package ID is `xyz.serenitty.volume`.

## Set up

Open Volume from your app list. The **Controls** tab lists the three controls
and shows what each one still needs.

1. **Quick Settings tile.** Tap **Add**. On Android 12 and earlier, open Quick
   Settings, tap Edit and add **Volume** yourself.
2. **Widgets.** Tap **Add strip** or **Add pill** and confirm in your launcher.
   You can also touch and hold the home screen, choose Widgets and add Volume.
3. **Floating slider.** Turn on the switch. The first time, Android opens its
   **Display over other apps** screen. Allow Volume there, go back and turn the
   switch on again.

## The pill

The same pill sits in Settings, in the panel and beside the edge handle.

- **Drag** along it to change media volume. Up raises the level on a vertical
  pill, and a drag toward the far end raises it on a horizontal one. Touching
  the pill changes nothing. The drag moves the level from where it was, and
  the pill's full length covers the whole range.
- **Tap the speaker** at its base to mute. Unmuting brings back the earlier
  level if nothing else changed the volume or the output in between. Otherwise
  it unmutes one step above silent.
- **Switch outputs.** On Android 14 or later, tap the output name in Settings
  or the panel to choose a speaker or headphones. Changing outputs ends a
  drag. Touch the pill again to adjust the new output.
- **Play or pause.** Tap the button beside the output in the panel. Android
  sends the same command as a headset button. If no app handles it, nothing
  plays. While the phone is locked, the panel controls volume only.
- **Keys and screen readers.** Arrow keys move the level one step. TalkBack
  reads the pill as a slider with its value.

The panel closes 3 seconds after your last touch or key press, or later if
Android's accessibility timeout asks for more time.

## Floating slider

Pick the style and the edge on the **Floating** tab.

- The **edge handle** is a thin strip at the edge of the screen. Tap it or
  swipe on it to open a pill beside it. A swipe that starts on the handle
  changes the volume at once. The pill closes 2 seconds after you let go, or
  when you touch elsewhere. Under **Edge handle**, choose a size and opacity.
- The **bar** stays on screen and takes the same drag without the pill.

Touch and hold the handle or the bar, then drag along the edge to move it.
Volume remembers one position for portrait and one for landscape. A
full-length bar spans its edge and stays put.

The slider hides when the screen turns off and returns after you unlock.
To bring it back after a reboot, turn on **Floating → Start after a restart**.
This is off by default and requires permission to display over other apps.

While the slider runs, a quiet notification offers **Stop** and **Settings**.
On Android 13 or later, Volume asks to show it when you turn the slider on in
Settings. The slider works either way.

## Widgets

| Widget | Size | Taps |
| --- | --- | --- |
| Volume (strip) | 3 × 1, resizable | Anywhere opens the panel. |
| Volume pill | 1 × 2 or 2 × 2 | The top raises one step, the bottom lowers one step, the speaker opens the panel. |

A pill too short for three touch targets opens the panel wherever you tap.
Launchers handle swipes on widgets themselves, so you drag in the panel.

Both widgets follow the level. A change you make in Volume shows at once. A
change made elsewhere, such as with the side keys, can take a couple of
seconds.

Each placed widget has its own settings. On Android 12 or later, touch and
hold the widget and open its settings. On Android 9 to 11 they appear when you
add the widget from the launcher's widget picker.

| Setting | Choices |
| --- | --- |
| Opens | The full panel, or a compact strip for horizontal panels. |
| Panel orientation | The widget's own, vertical, horizontal, or the same as the app. A pill's own is vertical and a strip's is horizontal. |
| Step zones | Pill only. Off makes a tap anywhere open the panel. |

## Quick Settings tiles

- **Volume** opens the panel. Its icon follows the level. On Android 10 or
  later the line under the label names the output, plus the percentage if you
  show it. Touch and hold the tile to open Settings.
- **Floating slider** turns the floating slider on and off. If Volume may not
  draw over other apps yet, the tile opens Settings instead.

## Settings

| Tab | What it holds |
| --- | --- |
| Controls | The live pill, control setup and volume limits. |
| Floating | Style, edge, handle size and opacity, and startup after reboot. |
| Look | Panel orientation, the bar, colors, wallpaper accents and percentages. |

- **Volume limit** caps changes from Volume at 40%, 60% or 80% of the current
  output's range. Pick **Off** to remove the limit. Choosing a limit leaves
  the current volume alone. The side keys and other apps can go higher.
  When several outputs play together, the lowest limit applies. Devices that
  Android reports as the same output share a limit. Android can switch
  outputs between the last check and the volume change, so the limit cannot
  guarantee a safe listening level.
- **Panel orientation** makes the pill vertical or horizontal in Settings and
  in the panel the tile opens.
- **Bar** length and thickness apply to the strip widget, its compact panel
  and the floating bar. To change a widget's footprint, touch and hold it and
  use the launcher's resize handles.
- **Colors** offers Material You, AMOLED, Dracula, Nord and Ayu. On Android 12
  or later each can take its accent from your wallpaper. AMOLED keeps the page
  black.
- **Show percentage** puts the number on the tile, the widgets, the panel and
  the floating slider. With it off, Settings and the panel show Android's
  volume steps and the widgets show the fill alone.

## Backup

The ⋮ menu holds **Export settings** and **Open backup**. Export saves your
Look settings, floating style, edge, handle size and opacity to a JSON file.
Open backup shows what the file contains before you tap **Replace**.

Output limits, startup after reboot, slider position, widget settings and
permissions stay on the device. Restoring a backup does not change the volume
or start the floating slider.

## Permissions

| Permission | Why |
| --- | --- |
| Change audio settings | To set media volume. |
| Run at startup | To start the floating slider after reboot if you opt in. |
| Display over other apps | For the floating slider. You grant it in Android's settings, and the tile and widgets work without it. |
| Notifications and foreground service | For the notification that keeps the floating slider running and lets you stop it. |

Volume doesn't request internet access.

## Build

Install Android SDK Platform 37 and point `JAVA_HOME` at JDK 21, then run:

```sh
./gradlew assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Its package ID
ends in `.debug`, so you can install it alongside the release.

## License

[MIT](LICENSE)

[releases]: https://github.com/hawkff/volume-slider/releases/latest
[obtainium]: https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22xyz.serenitty.volume%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fhawkff%2Fvolume-slider%22%2C%22author%22%3A%22hawkff%22%2C%22name%22%3A%22Volume%22%7D
