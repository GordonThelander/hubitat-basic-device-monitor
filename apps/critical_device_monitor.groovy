/*
 * Critical Device Monitor
 * Namespace: Hubitat Integrations
 * Version: 1.9.1
 *
 * Watches a chosen set of devices and sends a notification if any of
 * them goes quiet - no event of any kind - for longer than a configurable
 * number of hours. Uses Hubitat's own per-device getLastActivity()
 * timestamp, so it works across Zigbee, Z-Wave, LAN, virtual, and any
 * other device type without needing to know which attribute to watch.
 *
 * Also watches battery level on any monitored device that reports one,
 * and alerts once it drops below a configurable percentage.
 *
 * Optionally also pings a host (default 8.8.8.8) to watch internet
 * connectivity: on down, notifies, speaks, and turns the lights purple;
 * on recovery, notifies, speaks, and stands the lights down. Voice may
 * not be audible during a real outage if the configured speaker itself
 * needs internet (e.g. Chromecast/Google or Alexa speakers) - the lights
 * are the only channel guaranteed not to depend on that.
 *
 * Optional quiet hours for the internet check only: during the window,
 * down/up transitions stay completely silent (still tracked internally),
 * and a single summary notification fires at the end of the window
 * reporting roughly how long it was down, if at all. If the internet is
 * still down right as quiet hours end, that also speaks and turns the
 * lights purple, same as a fresh down event - it doesn't wait for the
 * outage to actually clear before escalating normally again. Water/
 * smoke/CO alerts are never subject to quiet hours - always instant, 24x7.
 *
 * Optionally runs a daily check (default 21:00) that turns selected
 * color lights purple and speaks a voice summary on selected speakers
 * if any monitored device is currently inactive or critically low on
 * battery (a separate, stricter threshold from the regular battery alert).
 * That same daily check also reports any contact/lock/garage door
 * currently open or unlocked - a snapshot, not a continuous watch.
 *
 * Water/smoke/CO devices are watched by event subscription, not polling:
 * the moment one trips, it immediately notifies, speaks, and turns the
 * lights purple. An hourly backstop re-checks current values in case a
 * device was already tripped before the app started or an event was missed.
 *
 * Optionally categorizes notifications for Gmail Notification Gateway
 * devices: water/smoke/CO alerts route to one Gmail group (default
 * "critical"), everything else routes to another (default "family"),
 * using that driver's "Group: ...,Subject: ...,<text>" prefix convention.
 * Only devices explicitly marked as Gmail devices get the prefix - any
 * other notifier type keeps receiving plain text, unaffected.
 */

import hubitat.helper.NetworkUtils

definition(
    name: 'Critical Device Monitor',
    namespace: 'Hubitat Integrations',
    author: 'Gordon Thelander',
    description: 'Alerts when selected devices go silent, their battery runs low, or the internet goes down. Immediate voice + light alert for water/smoke/CO. Optional daily voice + light digest for other critical issues.',
    category: 'Convenience',
    iconUrl: '',
    iconX2Url: '',
    singleInstance: true
)

preferences {
    page(name: 'mainPage')
}

def mainPage() {
    return dynamicPage(name: 'mainPage', title: 'Critical Device Monitor', install: true, uninstall: true) {
        section('Devices to monitor') {
            paragraph 'Pick the critical safety/security devices to watch. Each picker only lists devices that support that capability.'
            input 'contactDevices', 'capability.contactSensor',
                  title: 'Contact sensors (doors/windows)', multiple: true, required: false, submitOnChange: true
            input 'garageDoorDevices', 'capability.garageDoorControl',
                  title: 'Garage door openers', multiple: true, required: false, submitOnChange: true
            input 'lockDevices', 'capability.lock',
                  title: 'Locks', multiple: true, required: false, submitOnChange: true
            input 'motionDevices', 'capability.motionSensor',
                  title: 'Motion sensors', multiple: true, required: false, submitOnChange: true
            input 'waterDevices', 'capability.waterSensor',
                  title: 'Water/leak sensors', multiple: true, required: false, submitOnChange: true
            input 'smokeDevices', 'capability.smokeDetector',
                  title: 'Smoke detectors', multiple: true, required: false, submitOnChange: true
            input 'coDevices', 'capability.carbonMonoxideDetector',
                  title: 'Carbon monoxide detectors', multiple: true, required: false, submitOnChange: true
        }
        section('Silence alerts') {
            input 'silentHours', 'number',
                  title: 'Alert if a device is silent for this many hours', defaultValue: 24, required: true
        }
        section('Battery alerts') {
            input 'batteryThreshold', 'number',
                  title: 'Alert if a device\'s battery drops below this percent', defaultValue: 35, required: true
            paragraph 'Only applies to monitored devices that report a battery level - devices without one are ignored for this check.'
        }
        if (settings.waterDevices || settings.smokeDevices || settings.coDevices) {
            section('Safety alerts (water/smoke/CO)') {
                paragraph 'Instant, not polled: the moment any selected water, smoke, or CO device reports a change, it immediately sends a notification and, if configured below under Voice + light alerts, speaks a voice alert and turns the alert lights purple. An hourly backstop check also catches anything already tripped when the app starts or if an event was ever missed. When it clears, a matching notification + voice alert always fires too - this one is not gated behind "Also notify when a device recovers" below, since knowing a leak/smoke/CO condition has actually cleared is worth always hearing.'
            }
        }
        if (settings.enableDailyAlert || settings.enableInternetCheck || settings.waterDevices || settings.smokeDevices || settings.coDevices) {
            section('Voice + light alerts') {
                input 'alertLights', 'capability.colorControl',
                      title: 'Lights to turn purple when something is found', multiple: true, required: false
                input 'speechDevices', 'capability.speechSynthesis',
                      title: 'Speaker(s) to announce voice alerts', multiple: true, required: false
                input 'internetDownClip', 'text',
                      title: 'Recorded clip to play when the internet goes down (a file in the hub File Manager)',
                      defaultValue: 'cdm-internet-down.mp3', required: false
                paragraph 'Shared by the water/smoke/CO safety alert, the internet monitor, and the daily critical alert. For the safety alert and the internet monitor, lights stand down automatically when the condition clears; for the daily digest, they revert once whatever it flagged resolves (checked hourly, or immediately on retest).'
                input 'btnTestDaily', 'button', title: 'Test lights + voice now'
                input 'btnTestClip', 'button', title: 'Play the internet-down clip now'
            }
        }
        section('Internet monitor') {
            input 'enableInternetCheck', 'bool',
                  title: 'Monitor internet connectivity via ping', defaultValue: false, submitOnChange: true
            if (settings.enableInternetCheck) {
                input 'pingHost', 'text',
                      title: 'Host or IP to ping', defaultValue: '8.8.8.8', required: true
                input 'pingIntervalMinutes', 'enum',
                      title: 'Check every', options: ['1', '5', '10', '15', '30'], defaultValue: '5', required: true
                paragraph 'A down alert and an up (recovery) alert are both always sent for this check, regardless of the recovery notification setting below - notification, voice, and lights (if configured below under Voice + light alerts). Lights turn purple on down and stand down automatically on up. Note that voice alerts depend on your speaker/notification hardware having its own path that does not require internet - if it does not, only the lights are a reliable signal during an actual outage.'
                input 'enableQuietHours', 'bool',
                      title: 'Suppress notification/voice/lights for internet alerts during quiet hours', defaultValue: false, submitOnChange: true
                if (settings.enableQuietHours) {
                    input 'quietHoursStart', 'time',
                          title: 'Quiet hours start', required: true
                    input 'quietHoursEnd', 'time',
                          title: 'Quiet hours end', required: true
                    paragraph 'During this window, internet down/up is still tracked (visible in Status below) but stays completely silent - no notification, voice, or lights - so scheduled ISP maintenance overnight doesn\'t wake anyone. At the end of the window, if the internet went down at any point during it, you get one summary notification stating roughly how long it was down. Water/smoke/CO alerts are never affected by this - they stay instant, 24x7, regardless of quiet hours.'
                    input 'btnTestSummary', 'button', title: 'Send overnight summary now (test)'
                }
            }
        }
        section('Daily critical alert (voice + lights)') {
            input 'enableDailyAlert', 'bool',
                  title: 'Enable a daily voice + purple-light digest for inactive devices, critically low batteries, or open/unlocked contacts and locks',
                  defaultValue: false, submitOnChange: true
            if (settings.enableDailyAlert) {
                input 'dailyAlertTime', 'time',
                      title: 'Time to run the daily check (defaults to 9:00 PM if left blank)', required: false
                input 'criticalBatteryThreshold', 'number',
                      title: 'Critically low battery threshold for this alert (percent)', defaultValue: 30, required: true
                paragraph 'At the time above, this reports (once a day, all together): any device currently past the silence threshold, any device below the critical battery threshold here, and a snapshot of any contact sensor, lock, or garage door currently open or unlocked. It is a single point-in-time check, not continuous monitoring - nothing about this fires during the day.'
                paragraph 'The button below runs the real check right now, using your actual devices and thresholds - not a canned test message. If nothing currently qualifies, it will correctly report nothing (check the "Enable debug logging" box under Advanced to see that confirmed in Logs).'
                input 'btnTestDigest', 'button', title: 'Run daily digest now (test)'
            }
        }
        section('Notifications') {
            input 'notifiers', 'capability.notification',
                  title: 'Send alerts to', multiple: true, required: true
            input 'notifyOnRecovery', 'bool',
                  title: 'Also notify when a device recovers (reports again, or battery back above threshold)', defaultValue: false
            input 'gmailNotifiers', 'capability.notification',
                  title: 'Which of the above are Gmail Notification Gateway devices? (optional)',
                  multiple: true, required: false, submitOnChange: true
            if (settings.gmailNotifiers) {
                input 'gmailCriticalGroup', 'text',
                      title: 'Gmail group for safety-critical alerts (water/smoke/CO)', defaultValue: 'critical', required: true
                input 'gmailRoutineGroup', 'text',
                      title: 'Gmail group for all other alerts', defaultValue: 'family', required: true
                paragraph 'Devices picked above that are ALSO picked here get a categorized message ("Group: ...,Subject: ...,<text>") that the Gmail Notification Gateway driver routes to a different email audience by severity - water/smoke/CO alerts go to the critical group, everything else goes to the routine group. Devices not picked here just get the plain message text, unaffected. Only pick actual Gmail Notification Gateway devices here - any other notifier type (Pushover, SMS, mobile push) would show the raw "Group: ..." prefix as literal message text.'
            }
        }
        if (getMonitoredDevices() || settings.enableInternetCheck) {
            section('Status') {
                if (settings.enableInternetCheck) paragraph buildInternetStatus()
                if (getMonitoredDevices()) paragraph buildStatusSummary()
            }
        }
        section('Advanced') {
            input 'debugLogging', 'bool', title: 'Enable debug logging', defaultValue: false
            input 'btnTest', 'button', title: 'Send test notification'
        }
    }
}

def appButtonHandler(btn) {
    if (btn == 'btnTest') {
        sendAlert('Test notification from Critical Device Monitor.')
        // Also exercise the critical-group route if Gmail categorization is
        // configured, so both audiences can be confirmed with one tap.
        if (settings.gmailNotifiers) {
            sendAlert('Test CRITICAL notification from Critical Device Monitor.', true)
        }
    } else if (btn == 'btnTestDaily') {
        speakAlert('This is a test of the Critical Device Monitor daily voice alert.')
        flashLightsPurple()
    } else if (btn == 'btnTestClip') {
        playClip(settings.internetDownClip ?: 'cdm-internet-down.mp3')
    } else if (btn == 'btnTestDigest') {
        dailyCriticalCheck()
    } else if (btn == 'btnTestSummary') {
        sendOvernightSummary(true)
    }
}

def installed() {
    initialize()
}

def updated() {
    unschedule()
    unsubscribe()
    initialize()
}

def initialize() {
    if (state.silentAlerted == null) state.silentAlerted = [:]
    if (state.batteryAlerted == null) state.batteryAlerted = [:]
    // atomicState, not state: water/smoke/CO events can fire in rapid
    // succession (e.g. quick wet/dry testing), and state's per-execution
    // cached copy can lose an update if two handler runs overlap.
    // atomicState reads/writes storage directly on every access instead.
    if (atomicState.safetyAlerted == null) atomicState.safetyAlerted = [:]
    if (state.firstSeen == null) state.firstSeen = [:]
    if (state.digestAlerting == null) state.digestAlerting = false
    if (state.overnightDowntimeMs == null) state.overnightDowntimeMs = 0
    // Keep this zeroed whenever quiet hours is off, so re-enabling it later
    // never attributes stale leftover downtime to a night it didn't happen in.
    if (!settings.enableQuietHours) state.overnightDowntimeMs = 0
    runEvery1Hour(checkDevices)
    runIn(10, checkDevices)

    if (settings.enableInternetCheck) {
        scheduleInternetCheck()
        runIn(15, checkInternet)

        if (settings.enableQuietHours && settings.quietHoursEnd) {
            schedule(settings.quietHoursEnd, sendOvernightSummary)
        }
    }

    if (settings.enableDailyAlert) {
        scheduleDailyCheck()
    }

    // Water/smoke/CO are safety-critical, so they're event-driven, not
    // polled - subscribe fires the instant Hubitat delivers the event,
    // typically well under a second. checkDevices() (above) still runs an
    // hourly pass over these same devices as a backstop, in case a device
    // was already tripped before the app started or an event was ever missed.
    if (settings.waterDevices) subscribe(settings.waterDevices, 'water', safetyEventHandler)
    if (settings.smokeDevices) subscribe(settings.smokeDevices, 'smoke', safetyEventHandler)
    if (settings.coDevices) subscribe(settings.coDevices, 'carbonMonoxide', safetyEventHandler)
}

def scheduleDailyCheck() {
    if (settings.dailyAlertTime) {
        schedule(settings.dailyAlertTime, dailyCriticalCheck)
    } else {
        schedule('0 0 21 * * ?', dailyCriticalCheck)
    }
}

def scheduleInternetCheck() {
    switch (settings.pingIntervalMinutes ?: '5') {
        case '1':  runEvery1Minute(checkInternet);   break
        case '10': runEvery10Minutes(checkInternet); break
        case '15': runEvery15Minutes(checkInternet); break
        case '30': runEvery30Minutes(checkInternet); break
        default:   runEvery5Minutes(checkInternet)
    }
}

def getMonitoredDevices() {
    def all = []
    all.addAll(settings.contactDevices ?: [])
    all.addAll(settings.garageDoorDevices ?: [])
    all.addAll(settings.lockDevices ?: [])
    all.addAll(settings.motionDevices ?: [])
    all.addAll(settings.waterDevices ?: [])
    all.addAll(settings.smokeDevices ?: [])
    all.addAll(settings.coDevices ?: [])
    return all.unique { it.id }
}

def checkDevices() {
    checkSilence()
    checkBattery()
    checkSafety()
    checkDigestRecovery()
}

def checkSilence() {
    def thresholdMs = (settings.silentHours ?: 24).toBigDecimal() * 60 * 60 * 1000
    def alerted = state.silentAlerted ?: [:]
    def firstSeen = state.firstSeen ?: [:]

    getMonitoredDevices().each { dev ->
        def id = dev.id as String
        def last = dev.getLastActivity()

        // A device with no activity timestamp yet (freshly added, or the hub
        // just rebooted) gets a baseline of "now" so it isn't flagged the
        // moment it's selected, before it's had a chance to report anything.
        if (!last) {
            if (!firstSeen[id]) {
                firstSeen[id] = now()
                state.firstSeen = firstSeen
            }
            last = new Date(firstSeen[id] as Long)
        }

        def ageMs = now() - last.time
        def isSilent = ageMs >= thresholdMs
        def wasAlerted = alerted[id] == true

        if (isSilent && !wasAlerted) {
            def hrs = Math.floor(ageMs / 3600000.0) as int
            sendAlert("${dev.displayName} has not reported in ${hrs}h (threshold ${settings.silentHours}h).")
            alerted[id] = true
        } else if (!isSilent && wasAlerted) {
            alerted[id] = false
            if (settings.notifyOnRecovery) {
                sendAlert("${dev.displayName} is reporting again.")
            }
        }
    }
    state.silentAlerted = alerted
}

def checkBattery() {
    def threshold = (settings.batteryThreshold ?: 35).toBigDecimal()
    def alerted = state.batteryAlerted ?: [:]

    getMonitoredDevices().each { dev ->
        if (!dev.hasAttribute('battery')) return
        def id = dev.id as String
        def battery = dev.currentValue('battery')
        if (battery == null || !battery.toString().isNumber()) return

        def batteryPct = battery.toString().toBigDecimal()
        def isLow = batteryPct < threshold
        def wasAlerted = alerted[id] == true

        if (isLow && !wasAlerted) {
            sendAlert("${dev.displayName} battery is low: ${batteryPct}% (threshold ${threshold}%).")
            alerted[id] = true
        } else if (!isLow && wasAlerted) {
            alerted[id] = false
            if (settings.notifyOnRecovery) {
                sendAlert("${dev.displayName} battery recovered: ${batteryPct}%.")
            }
        }
    }
    state.batteryAlerted = alerted
}

// Water/smoke/CO are safety-critical: unlike everything else in this app,
// a trip here escalates immediately (notification + voice + purple lights).
// safetyEventHandler() below is the real-time path, firing the instant
// Hubitat delivers the event. checkSafety() is a backstop only - it runs
// as part of the existing hourly checkDevices() pass, re-checking current
// values in case a device was already tripped before the app started, or
// an event was ever missed.
def checkSafety() {
    settings.waterDevices?.each { dev -> evaluateSafety(dev, 'water', dev.currentValue('water')) }
    settings.smokeDevices?.each { dev -> evaluateSafety(dev, 'smoke', dev.currentValue('smoke')) }
    settings.coDevices?.each { dev -> evaluateSafety(dev, 'carbonMonoxide', dev.currentValue('carbonMonoxide')) }
}

def safetyEventHandler(evt) {
    evaluateSafety(evt.device, evt.name, evt.value)
}

def evaluateSafety(dev, String attr, value) {
    def labels = [water: 'Water/leak', smoke: 'Smoke', carbonMonoxide: 'Carbon monoxide']
    def badValues = [water: 'wet', smoke: 'detected', carbonMonoxide: 'detected']
    def label = labels[attr] ?: attr
    def badValue = badValues[attr]
    if (!badValue) return

    def id = dev.id as String
    def alerted = atomicState.safetyAlerted ?: [:]
    def isTripped = value?.toString()?.toLowerCase() == badValue
    def wasAlerted = alerted[id] == true

    if (isTripped && !wasAlerted) {
        def msg = "${dev.displayName}: ${label} detected."
        sendAlert(msg, true)
        speakAlert(msg)
        flashLightsPurple()
        alerted[id] = true
    } else if (!isTripped && wasAlerted) {
        alerted[id] = false
        // Unlike the recovery notification for silence/battery, this one is
        // not gated behind "Also notify when a device recovers" - knowing a
        // leak/smoke/CO condition has actually cleared is safety-relevant
        // enough that it always announces, the same way the internet up/down
        // alert always fires both ways regardless of that shared setting.
        def msg = "${dev.displayName}: ${label} has cleared."
        sendAlert(msg, true)
        speakAlert(msg)
        revertLightsAfterClear()
    }
    atomicState.safetyAlerted = alerted
}

def checkInternet() {
    if (!settings.enableInternetCheck) return
    def host = (settings.pingHost ?: '8.8.8.8').trim()
    def up = isHostUp(host)
    def status = state.internetStatus ?: [up: true, downSince: null]
    def wasUp = status.up != false
    def quiet = isInQuietHours()

    if (wasUp && !up) {
        status.downSince = now()
        if (quiet) {
            if (debugLogging) log.debug "Critical Device Monitor: internet down during quiet hours - staying silent."
        } else {
            def msg = "Internet appears to be DOWN - ping to ${host} failed."
            sendAlert(msg)
            // A recorded clip from the hub's File Manager, never speech: the hub makes its voice audio in the cloud,
            // so with the internet down a Google speaker is handed an empty address, and the hub's Chromecast driver
            // retries it every few minutes forever, chiming each time and holding back every later announcement
            // (24 Dec 2026).
            playClip(settings.internetDownClip ?: 'cdm-internet-down.mp3')
            flashLightsPurple()
        }
    } else if (!wasUp && up) {
        if (quiet && status.downSince) {
            state.overnightDowntimeMs = (state.overnightDowntimeMs ?: 0) + (now() - (status.downSince as Long))
            if (debugLogging) log.debug "Critical Device Monitor: internet back up during quiet hours - staying silent, added to overnight total."
        } else {
            def msg = "Internet is back UP - ping to ${host} succeeded."
            sendAlert(msg)
            speakAlert(msg)
            revertLightsAfterClear()
        }
        status.downSince = null
    }
    status.up = up
    status.lastChecked = now()
    state.internetStatus = status
}

// Fails open (treats as NOT quiet hours) on any error, so a bad time
// value can never accidentally suppress a real internet-down alert.
//
// Deliberately NOT using Hubitat's timeOfDayIsBetween() here - a live
// overnight window (21:30-06:00) fired the "loud" path in the middle of
// the night instead of staying silent, which timeOfDayIsBetween()'s
// undocumented handling of a from-time later than the to-time was
// presumably responsible for. This instead reduces start/end/now to
// minutes-since-midnight in the hub's own timezone and compares them
// directly, so the overnight-wrap case is explicit, auditable logic
// rather than depending on unverified platform behavior.
def isInQuietHours() {
    if (!settings.enableQuietHours || !settings.quietHoursStart || !settings.quietHoursEnd) return false
    try {
        def tz = location.timeZone
        def startCal = Calendar.getInstance(tz)
        startCal.setTime(toDateTime(settings.quietHoursStart))
        def endCal = Calendar.getInstance(tz)
        endCal.setTime(toDateTime(settings.quietHoursEnd))
        def nowCal = Calendar.getInstance(tz)
        nowCal.setTime(new Date())

        def startMin = startCal.get(Calendar.HOUR_OF_DAY) * 60 + startCal.get(Calendar.MINUTE)
        def endMin   = endCal.get(Calendar.HOUR_OF_DAY) * 60 + endCal.get(Calendar.MINUTE)
        def nowMin   = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)

        if (startMin == endMin) return false
        if (startMin < endMin) {
            // Same-day window, e.g. 09:00-17:00
            return nowMin >= startMin && nowMin < endMin
        }
        // Overnight window, e.g. 21:30-06:00 - quiet if after start OR before end
        return nowMin >= startMin || nowMin < endMin
    } catch (e) {
        log.warn "Critical Device Monitor: could not evaluate quiet hours, treating as not-quiet: ${e.message}"
        return false
    }
}

def sendOvernightSummary(boolean forceTest = false) {
    if (!settings.enableInternetCheck || !settings.enableQuietHours) return

    // If the outage was still ongoing when quiet hours ended, fold in the
    // time from downSince up to now before resetting - otherwise that
    // final stretch would never get counted anywhere.
    def status = state.internetStatus
    def stillDown = status?.up == false
    if (stillDown && status?.downSince) {
        state.overnightDowntimeMs = (state.overnightDowntimeMs ?: 0) + (now() - (status.downSince as Long))
        status.downSince = now()
        state.internetStatus = status
    }

    def downtimeMs = state.overnightDowntimeMs ?: 0
    if (downtimeMs <= 0 && !forceTest && !stillDown) {
        if (debugLogging) log.debug "Critical Device Monitor: overnight summary found no downtime to report."
        return
    }

    def minutes = Math.round(downtimeMs / 60000.0)
    def msg = downtimeMs > 0
        ? "Overnight summary: internet was down for approximately ${minutes} minute${minutes == 1 ? '' : 's'} during quiet hours."
        : "Overnight summary: internet stayed up throughout quiet hours."
    sendAlert(msg)

    state.overnightDowntimeMs = 0

    // Quiet hours are over, but the outage isn't - treat it like a fresh
    // down event now, same as if it had started this moment, rather than
    // silently degrading to "one email you might miss" for the rest of
    // an outage that continues into the day.
    if (stillDown) {
        speakAlert("Internet is still down as quiet hours end.")
        flashLightsPurple()
    }
}

// Hubitat's NetworkUtils.ping() result shape isn't confirmed against a live
// hub - packetsReceived/packetLoss are the commonly documented fields, but
// if this always reports DOWN in practice, check the logged raw result below
// and adjust which field is read.
def isHostUp(String host) {
    def result
    try {
        result = NetworkUtils.ping(host, 1)
    } catch (e) {
        if (debugLogging) log.debug "Critical Device Monitor: ping to ${host} raised ${e.class.simpleName}: ${e.message}"
        return false
    }
    if (result == null) return false
    try { if (result.packetsReceived != null) return (result.packetsReceived as int) > 0 } catch (ignored) {}
    try { if (result.packetLoss != null) return (result.packetLoss as double) < 100 } catch (ignored) {}
    log.warn "Critical Device Monitor: could not interpret ping result for ${host}: ${result}"
    return false
}

// Shared by dailyCriticalCheck() (the full alert - runs only at the chosen
// time or via the test button) and checkDigestRecovery() (revert-only,
// runs hourly as part of checkDevices() - never generates a new alert,
// only clears a previous one once nothing qualifies anymore).
def collectDigestIssues() {
    def silentHrs = (settings.silentHours ?: 24).toBigDecimal()
    def criticalBattery = (settings.criticalBatteryThreshold ?: 30).toBigDecimal()

    def inactiveNames = []
    def lowBatteryNames = []
    def openNames = []

    getMonitoredDevices().each { dev ->
        def last = dev.getLastActivity()
        if (last) {
            def ageHrs = (now() - last.time) / 3600000.0
            if (ageHrs >= silentHrs) inactiveNames << dev.displayName
        }
        if (dev.hasAttribute('battery')) {
            def battery = dev.currentValue('battery')
            if (battery != null && battery.toString().isNumber() && battery.toString().toBigDecimal() < criticalBattery) {
                lowBatteryNames << "${dev.displayName} (${battery}%)"
            }
        }
    }

    // A point-in-time snapshot, not a "left open too long" duration check -
    // reports whatever's currently open/unlocked at the moment this runs.
    settings.contactDevices?.each { dev ->
        if (dev.currentValue('contact')?.toString()?.toLowerCase() == 'open') openNames << "${dev.displayName} (open)"
    }
    settings.lockDevices?.each { dev ->
        if (dev.currentValue('lock')?.toString()?.toLowerCase() == 'unlocked') openNames << "${dev.displayName} (unlocked)"
    }
    settings.garageDoorDevices?.each { dev ->
        def doorState = dev.currentValue('door')?.toString()?.toLowerCase()
        if (doorState in ['open', 'opening']) openNames << "${dev.displayName} (${doorState})"
    }

    return [inactive: inactiveNames, lowBattery: lowBatteryNames, open: openNames]
}

def buildDigestMessage(Map issues) {
    def parts = []
    if (issues.inactive) parts << "${issues.inactive.size()} device${issues.inactive.size() == 1 ? '' : 's'} inactive: ${issues.inactive.join(', ')}"
    if (issues.lowBattery) parts << "${issues.lowBattery.size()} device${issues.lowBattery.size() == 1 ? '' : 's'} with critically low battery: ${issues.lowBattery.join(', ')}"
    if (issues.open) parts << "${issues.open.size()} device${issues.open.size() == 1 ? '' : 's'} currently open or unlocked: ${issues.open.join(', ')}"
    return "Critical device alert. " + parts.join(". ") + "."
}

def dailyCriticalCheck() {
    if (!settings.enableDailyAlert) return
    def issues = collectDigestIssues()

    if (!issues.inactive && !issues.lowBattery && !issues.open) {
        if (debugLogging) log.debug "Critical Device Monitor: daily check found nothing to report."
        revertDigestIfClear(issues)
        return
    }

    def message = buildDigestMessage(issues)
    sendAlert(message)
    speakAlert(message)
    flashLightsPurple()
    state.digestAlerting = true
}

// Revert-only backstop, run hourly alongside the other checks. Never
// generates a new alert - only clears a previously-alerted digest once
// everything it flagged has actually resolved, so the lights (and a
// "cleared" notification) don't have to wait for the next scheduled run.
// dailyCriticalCheck() also calls this directly when it finds nothing, so
// re-running the test button right after fixing something reverts it
// immediately instead of waiting up to an hour for this backstop.
def checkDigestRecovery() {
    if (!settings.enableDailyAlert) return
    if (state.digestAlerting != true) return
    revertDigestIfClear(collectDigestIssues())
}

def revertDigestIfClear(Map issues) {
    if (issues.inactive || issues.lowBattery || issues.open) return
    if (state.digestAlerting != true) return

    state.digestAlerting = false
    def msg = "Critical device alert has cleared."
    sendAlert(msg)
    speakAlert(msg)
    revertLightsAfterClear()
}

def speakAlert(String msg) {
    if (!settings.speechDevices) {
        if (debugLogging) log.debug "Critical Device Monitor: no speech devices configured - voice alert skipped: ${msg}"
        return
    }
    if (state.internetStatus?.up == false) {
        log.info "Critical Device Monitor: internet is down, so voice alert skipped (the hub cannot make speech offline): ${msg}"
        return
    }
    settings.speechDevices.each { it.speak(msg) }
}

// Plays a file from the hub's own File Manager, which a speaker fetches from the hub with no internet needed.
def playClip(String file) {
    file = file?.trim()
    if (!file || !settings.speechDevices) return
    def url = "http://${location.hub.localIP}/local/${URLEncoder.encode(file, 'UTF-8').replace('+', '%20')}"
    settings.speechDevices.each { dev ->
        if (dev.hasCommand('playTrack')) dev.playTrack(url)
        else log.info "Critical Device Monitor: ${dev.displayName} cannot play a recorded clip, skipped"
    }
}

def flashLightsPurple() {
    if (!settings.alertLights) {
        if (debugLogging) log.debug "Critical Device Monitor: no alert lights configured - purple alert skipped."
        return
    }
    settings.alertLights.each { light ->
        try {
            if (light.hasCommand('on')) light.on()
            light.setColor([hue: 75, saturation: 100, level: 100])
        } catch (e) {
            log.warn "Critical Device Monitor: could not set ${light.displayName} to purple: ${e.message}"
        }
    }
}

// Stand-down sequence when a water/smoke/CO condition clears: back to a
// normal-looking warm white briefly, then off - rather than just leaving
// the lights purple, which is still what happens for the daily digest
// (that check has no paired "recovery" moment to revert on).
def revertLightsAfterClear() {
    if (!settings.alertLights) return
    settings.alertLights.each { light ->
        try {
            if (light.hasCommand('setColorTemperature')) light.setColorTemperature(3000)
            if (light.hasCommand('setLevel')) light.setLevel(50)
        } catch (e) {
            log.warn "Critical Device Monitor: could not revert ${light.displayName} after clear: ${e.message}"
        }
    }
    runIn(5, turnOffAlertLights)
}

def turnOffAlertLights() {
    if (!settings.alertLights) return
    settings.alertLights.each { light ->
        try {
            if (light.hasCommand('off')) light.off()
        } catch (e) {
            log.warn "Critical Device Monitor: could not turn off ${light.displayName}: ${e.message}"
        }
    }
}

// critical=true only for water/smoke/CO (both trip and clear) - everything
// else (silence, battery, internet, daily digest) defaults to false, so
// every existing call site that doesn't pass this argument is unaffected.
def sendAlert(String msg, boolean critical = false) {
    if (debugLogging) log.debug "Critical Device Monitor: ${msg}"
    if (!settings.notifiers) {
        log.warn "Critical Device Monitor: no notification devices configured - alert not sent: ${msg}"
        return
    }
    // Devices in both "Send alerts to" and "Gmail Notification Gateway
    // devices" get a Group:/Subject: prefixed message the Gmail driver
    // routes by audience; everyone else just gets the plain text, so a
    // non-Gmail notifier (Pushover, mobile push) never sees the raw prefix.
    def gmailIds = (settings.gmailNotifiers ?: []).collect { it.id } as Set
    def group = critical ? (settings.gmailCriticalGroup ?: 'critical') : (settings.gmailRoutineGroup ?: 'family')
    def subject = critical ? 'URGENT - Critical Device Monitor' : 'Critical Device Monitor'
    settings.notifiers.each { dev ->
        if (dev.id in gmailIds) {
            dev.deviceNotification("Group: ${group},Subject: ${subject},${msg}")
        } else {
            dev.deviceNotification(msg)
        }
    }
}

def formatAge(Long ms) {
    if (!ms) return null
    def ageHrs = (now() - ms) / 3600000.0
    return ageHrs < 1 ? "${Math.round(ageHrs * 60)}m" : "${ageHrs.toInteger()}h"
}

def getStatusCategories() {
    return [
        [key: 'contactDevices',    label: 'Contact'],
        [key: 'garageDoorDevices', label: 'Garage Door'],
        [key: 'lockDevices',       label: 'Lock'],
        [key: 'motionDevices',     label: 'Motion'],
        [key: 'waterDevices',      label: 'Water/Leak'],
        [key: 'smokeDevices',      label: 'Smoke'],
        [key: 'coDevices',         label: 'Carbon Monoxide'],
    ]
}

def buildStatusSummary() {
    def silentThresholdMs = (settings.silentHours ?: 24).toBigDecimal() * 60 * 60 * 1000
    def batteryThreshold = (settings.batteryThreshold ?: 35).toBigDecimal()
    def firstSeen = state.firstSeen ?: [:]
    def sb = new StringBuilder()
    def any = false

    // One shared table for every category, instead of a separate table per
    // category - a fresh <table> per group auto-sizes its own columns from
    // its own content, so "Last Seen"/"Battery" drift out of alignment
    // between groups. A single table with a full-width divider row per
    // category keeps the grouped look while every column lines up.
    sb << "<div style='overflow-x:auto;-webkit-overflow-scrolling:touch;'>"
    sb << "<table style='width:100%;min-width:480px;border-collapse:collapse;table-layout:fixed;'>"
    sb << "<colgroup><col style='width:45%;'><col style='width:35%;'><col style='width:20%;'></colgroup>"
    sb << "<tr>" +
          "<th style='text-align:left;border-bottom:1px solid #999;padding:2px 8px 2px 0;'>Device</th>" +
          "<th style='text-align:left;border-bottom:1px solid #999;padding:2px 8px;'>Last Seen</th>" +
          "<th style='text-align:left;border-bottom:1px solid #999;padding:2px 8px;'>Battery</th>" +
          "</tr>"

    getStatusCategories().each { cat ->
        def devices = (settings[cat.key] ?: []).sort { it.displayName }
        if (!devices) return
        any = true

        sb << "<tr><td colspan='3' style='padding:8px 0 2px 0;font-weight:bold;'>${cat.label}</td></tr>"

        devices.each { dev ->
            def id = dev.id as String
            def last = dev.getLastActivity()
            def lastStr
            def isSilentNow
            if (last) {
                lastStr = last.format('yy/dd/MM HH:mm')
                isSilentNow = (now() - last.time) >= silentThresholdMs
            } else {
                lastStr = 'never'
                def fs = firstSeen[id]
                isSilentNow = fs ? (now() - (fs as Long)) >= silentThresholdMs : false
            }
            if (isSilentNow) lastStr += " <b style='color:#c62828;'>SILENT</b>"

            def batteryStr = '-'
            if (dev.hasAttribute('battery')) {
                def battery = dev.currentValue('battery')
                if (battery != null) {
                    batteryStr = "${battery}%"
                    if (battery.toString().isNumber() && battery.toString().toBigDecimal() < batteryThreshold) {
                        batteryStr += " <b style='color:#c62828;'>LOW</b>"
                    }
                } else {
                    batteryStr = 'unknown'
                }
            }

            sb << "<tr>" +
                  "<td style='padding:2px 8px 2px 0;white-space:nowrap;'>${dev.displayName}</td>" +
                  "<td style='padding:2px 8px;white-space:nowrap;'>${lastStr}</td>" +
                  "<td style='padding:2px 8px;white-space:nowrap;'>${batteryStr}</td>" +
                  "</tr>"
        }
    }

    sb << "</table></div>"

    return any ? sb.toString() : 'No devices selected yet.'
}

def buildInternetStatus() {
    def host = settings.pingHost ?: '8.8.8.8'
    def status = state.internetStatus
    if (!status?.lastChecked) return "Internet (${host}): not checked yet."
    if (status.up) return "Internet (${host}): UP - last checked ${formatAge(status.lastChecked)} ago."
    return "Internet (${host}): DOWN - since ${formatAge(status.downSince)} ago."
}
