# Critical Device Monitor for Hubitat

Watches your critical safety/security devices - contact sensors, garage door openers, locks, motion sensors, water/leak sensors, smoke and CO detectors - plus your internet connection, and alerts you when something needs attention: a device stops reporting entirely, a device's battery runs low, water/smoke/CO is detected, the internet goes down, or a contact/lock/garage door is currently open or unlocked.

## What it does

- **Device selection is capability-scoped, not "any device"** - separate pickers for contact sensors, garage door openers, locks, motion sensors, water/leak sensors, smoke detectors, and carbon monoxide detectors. Each picker only lists devices that actually support that capability.
- **Silence alerts** - works across Zigbee, Z-Wave, LAN, virtual, and any other device type without needing to know which attribute to watch. Alerts once a device has been silent past a threshold you set (default 24 hours). Checked hourly.
- **Battery alerts** - any monitored device that reports a battery level is checked; alerts once when it drops below a threshold you set (default 35%). Devices without a battery are simply ignored for this check.
- **Safety alerts (water/smoke/CO)** - instant, not polled. The moment a selected water, smoke, or CO device reports a change, it immediately sends a notification and, if configured, speaks a voice alert and turns the alert lights purple. An hourly backstop also catches anything already tripped when the app starts, or in the rare case an event was missed. When it clears, a matching notification and voice alert always fire, and the lights stand down: revert to a warm white briefly, then turn off.
- **Internet monitor (optional)** - pings a host of your choice (default 8.8.8.8) on an interval you pick. On down, sends a notification, speaks, and turns the alert lights purple; on recovery, notifies, speaks, and stands the lights down. Worth knowing: during a real outage, notification and voice may not reach you if the devices delivering them (email, mobile push, Chromecast/Google or Alexa speakers) themselves depend on internet access - the lights are the one channel most likely to survive it, since local light control doesn't need your internet connection.
- **Quiet hours for the internet monitor (optional)** - a window you set (e.g. overnight) during which internet down/up transitions stay completely silent - no notification, voice, or lights - so scheduled ISP maintenance doesn't wake anyone. Still tracked in Status underneath. At the end of the window, if the internet went down at any point during it, you get one summary notification with roughly how long it was down. If it's still down right as the window ends, that also speaks and turns the lights purple at that moment, same as a fresh down event - it won't silently wait for the outage to actually clear before saying anything further. This only affects the internet monitor - water/smoke/CO alerts are always instant, 24x7, with no quiet-hours exception. Includes a "Send overnight summary now" test button.
- **Daily critical alert (optional)** - at a single time you set (default 9:00 PM), reports everything in one consolidated notification + voice + light alert: any device currently past the silence threshold, any device below a separate, stricter "critically low battery" threshold, and a snapshot of any contact sensor, lock, or garage door currently open or unlocked. A single once-a-day check, not continuous monitoring - does nothing on days when nothing is wrong. Once whatever it flagged actually resolves, it sends a "cleared" notification + voice and stands down the lights - checked hourly, or immediately if you re-run the test button. Includes a "Run daily digest now" button that runs the real check on demand, against your actual devices and thresholds, instead of waiting for the scheduled time.
- **Voice + light alerts** - lights and speakers used by the safety alert, the internet monitor, and the daily digest are configured once and shared between all three. Lights stand down automatically once whatever triggered them clears. Includes a "Test lights + voice now" button.
- Every alert fires once and won't repeat until it recovers. Optional notification when a device recovers or its battery climbs back above threshold - water/smoke/CO recovery always notifies regardless of that setting, since knowing a safety condition has actually cleared matters.
- A live status table on the settings page, grouped by category and sorted alphabetically within each group, showing last-seen time, battery level, and any active alert - plus an internet status line if that's enabled. Mobile-friendly.
- A "Send test notification" button to confirm your notification device works without waiting on any threshold.
- **Gmail categorization (optional)** - if you use the [Gmail Notification Gateway](https://github.com/GordonThelander/hubitat-gmail-notification-gateway) driver, pick which of your notification devices are Gmail ones and this routes water/smoke/CO alerts to one Gmail group (default `critical`) and everything else to another (default `family`), using that driver's `Group: ...,Subject: ...,<text>` prefix convention. Devices not marked as Gmail are unaffected and keep getting plain text - safe to leave non-Gmail notifiers (Pushover, mobile push) selected alongside a Gmail one.

## What's included

- `apps/critical_device_monitor.groovy` - the whole app, no drivers required.

## Installation

1. In the Hubitat admin UI, go to **Apps Code > New App**, paste in `apps/critical_device_monitor.groovy`, and save.
2. Go to **Apps > Add User App**, select **Critical Device Monitor**.

## Setup

1. **Select devices to watch**, one picker per category (contact, garage door, lock, motion, water, smoke, CO) - only devices with that capability show up.
2. **Alert if a device is silent for this many hours** - defaults to 24.
3. **Alert if a device's battery drops below this percent** - defaults to 35.
4. If you selected any water/smoke/CO devices, that's instant automatically - nothing else to configure there.
5. If you want voice/light alerts, set **Lights to turn purple** and **Speaker(s) to announce voice alerts**.
6. Optionally turn on **Monitor internet connectivity via ping**, set the host and check interval. If you want quiet hours, turn on **Suppress notification/voice/lights for internet alerts during quiet hours** and set a start/end time.
7. Optionally enable the **daily critical alert**: set a time (defaults to 9:00 PM if left blank) and the critical battery percent (default 30). Tap **Run daily digest now** to verify it right away rather than waiting for the scheduled time.
8. **Send alerts to** - pick one or more devices that support Hubitat's Notification capability (e.g. the Hubitat mobile app, Pushover).
9. Optionally enable **Also notify when a device recovers**.
10. If any of those are Gmail Notification Gateway devices and you want severity-based routing, pick them under **Which of the above are Gmail Notification Gateway devices?**, then set the two group names (defaults are `critical` and `family`).
11. Tap **Send test notification** (and, if configured, **Test lights + voice now**) to confirm delivery, then **Done** to save.

A device that has never reported any activity since being added (or since the hub last rebooted) is given a baseline of "now" when first checked, so it won't be flagged the moment it's selected.

## Notes

- Silence/battery monitoring, the status table, the internet monitor (detection, notification, voice, and lights on both down and up), the water/smoke/CO safety alerts (trip, recovery, and light stand-down), and Gmail categorization (confirmed with a real water-leak test, delivered correctly to both intended recipients) have all been confirmed on a live hub.
- **v1.9.1 fixes a real overnight bug**: quiet hours failed to suppress an internet up/down transition in the middle of the night, sending a notification and turning the lights on when it should have stayed silent until morning. The suspected cause was Hubitat's `timeOfDayIsBetween()` not reliably handling a window whose start time is later than its end time (e.g. 21:30-06:00) - replaced with a plain minutes-since-midnight comparison, hand-verified against the exact time of the incident plus the window boundaries before deploying. Quiet hours has not been re-observed live since this fix.
- If email/push notifications don't reach you during an actual outage, that's expected unless those specific notification devices have their own internet-independent delivery path - most (Gmail-based notifiers, mobile app push) do not. The lights are the reliable fallback for this specific scenario. Separately, Hubitat's own push notification delivery (the native mobile app, and anything proxying through it) has been observed - on unrelated automations, not this app - silently queuing for hours and only delivering in a batch on hub restart, which is a further reason not to rely on push alone for anything critical.

## License

Apache License 2.0 - see [LICENSE](LICENSE).
