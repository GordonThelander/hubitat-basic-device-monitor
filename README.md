# Critical Device Monitor for Hubitat

Watches your critical safety/security devices - contact sensors, garage door openers, locks, motion sensors, water/leak sensors, smoke and CO detectors - plus your internet connection, and alerts you when something needs attention: a device stops reporting entirely, a device's battery runs low, or the internet goes down.

## What it does

- **Device selection is capability-scoped, not "any device"** - separate pickers for contact sensors, garage door openers, locks, motion sensors, water/leak sensors, smoke detectors, and carbon monoxide detectors. Each picker only lists devices that actually support that capability.
- **Silence alerts** - uses Hubitat's own per-device "last activity" timestamp, so it works across Zigbee, Z-Wave, LAN, virtual, and any other device type without needing to know which attribute to watch. Alerts once a device has been silent past a threshold you set (default 24 hours).
- **Battery alerts** - any monitored device that reports a battery level is also checked; alerts once when it drops below a threshold you set (default 35%). Devices without a battery are simply ignored for this check.
- **Internet monitor (optional)** - pings a host of your choice (default 8.8.8.8) on an interval you pick (1/5/10/15/30 minutes). Sends an alert when it goes down, and another when it comes back up - both always fire, independent of the recovery-notification setting used for devices/battery.
- Device checks run every hour. Each alert fires once and won't repeat until it recovers (or the condition happens again after recovering).
- Optional "recovery" notification when a previously-alerting device reports again or its battery climbs back above threshold.
- Shows a live status line per monitored device (last seen, battery level, alert state) plus internet status, right on the settings page.
- Includes a "Send test notification" button to confirm your notification device works without waiting on any threshold.

## What's included

- `apps/critical_device_monitor.groovy` - the whole app, no drivers required.

## Installation

1. In the Hubitat admin UI, go to **Apps Code > New App**, paste in `apps/critical_device_monitor.groovy`, and save.
2. Go to **Apps > Add User App**, select **Critical Device Monitor**.

## Setup

1. **Select devices to watch**, one picker per category (contact, garage door, lock, motion, water, smoke, CO) - only devices with that capability show up.
2. **Alert if a device is silent for this many hours** - defaults to 24.
3. **Alert if a device's battery drops below this percent** - defaults to 35.
4. Optionally turn on **Monitor internet connectivity via ping**, set the host and check interval.
5. **Send alerts to** - pick one or more devices that support Hubitat's Notification capability (e.g. the Hubitat mobile app, Pushover).
6. Optionally enable **Also notify when a device recovers**.
7. Tap **Send test notification** to confirm delivery, then **Done** to save.

A device that has never reported any activity since being added (or since the hub last rebooted) is given a baseline of "now" when first checked, so it won't be flagged the moment it's selected.

## Notes

- This app has been checked with a local Groovy syntax compiler only; that confirms the code parses, not that it behaves correctly in Hubitat's actual sandbox. It has not yet been tested on a live hub.
- The internet-check feature uses Hubitat's `hubitat.helper.NetworkUtils.ping()`, which can't be exercised by a local Groovy compiler at all (it's a platform-only class). The field names it reads off the ping result (`packetsReceived`, `packetLoss`) are the commonly documented ones, but this specifically needs a real-hub check - if internet status always reports DOWN, check the logs for a line like "could not interpret ping result" and adjust the field name in `isHostUp()`.
