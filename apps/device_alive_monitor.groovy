/*
 * Device Alive Monitor
 * Namespace: Hubitat Integrations
 * Version: 1.0.0
 *
 * Watches a chosen set of devices and sends a notification if any of
 * them goes quiet - no event of any kind - for longer than a configurable
 * number of hours. Uses Hubitat's own per-device getLastActivity()
 * timestamp, so it works across Zigbee, Z-Wave, LAN, virtual, and any
 * other device type without needing to know which attribute to watch.
 */

definition(
    name: 'Device Alive Monitor',
    namespace: 'Hubitat Integrations',
    author: 'Gordon Thelander',
    description: 'Alerts when selected devices stop reporting for a configurable number of hours.',
    category: 'Convenience',
    iconUrl: '',
    iconX2Url: '',
    singleInstance: true
)

preferences {
    page(name: 'mainPage')
}

def mainPage() {
    return dynamicPage(name: 'mainPage', title: 'Device Alive Monitor', install: true, uninstall: true) {
        section('Devices to monitor') {
            input 'monitoredDevices', 'capability.*',
                  title: 'Select devices to watch', multiple: true, required: true, submitOnChange: true
        }
        section('Alert settings') {
            input 'silentHours', 'number',
                  title: 'Alert if a device is silent for this many hours', defaultValue: 24, required: true
            input 'notifiers', 'capability.notification',
                  title: 'Send the alert to', multiple: true, required: true
            input 'notifyOnRecovery', 'bool',
                  title: 'Also notify when a device reports again after an alert', defaultValue: false
        }
        if (settings.monitoredDevices) {
            section('Status') {
                paragraph buildStatusSummary()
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
        sendAlert('Test notification from Device Alive Monitor.')
    }
}

def installed() {
    initialize()
}

def updated() {
    unschedule()
    initialize()
}

def initialize() {
    if (state.alerted == null) state.alerted = [:]
    if (state.firstSeen == null) state.firstSeen = [:]
    runEvery1Hour(checkDevices)
    runIn(10, checkDevices)
}

def checkDevices() {
    def thresholdMs = (settings.silentHours ?: 24).toBigDecimal() * 60 * 60 * 1000
    def alerted = state.alerted ?: [:]
    def firstSeen = state.firstSeen ?: [:]

    settings.monitoredDevices?.each { dev ->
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
    state.alerted = alerted
}

def sendAlert(String msg) {
    if (debugLogging) log.debug "Device Alive Monitor: ${msg}"
    if (!settings.notifiers) {
        log.warn "Device Alive Monitor: no notification devices configured - alert not sent: ${msg}"
        return
    }
    settings.notifiers.each { it.deviceNotification(msg) }
}

def buildStatusSummary() {
    if (!settings.monitoredDevices) return 'No devices selected yet.'
    def alerted = state.alerted ?: [:]
    def lines = settings.monitoredDevices.collect { dev ->
        def id = dev.id as String
        def last = dev.getLastActivity()
        def ageStr
        if (!last) {
            ageStr = 'no activity recorded yet'
        } else {
            def ageHrs = (now() - last.time) / 3600000.0
            ageStr = ageHrs < 1 ? "${Math.round(ageHrs * 60)}m ago" : "${ageHrs.toInteger()}h ago"
        }
        def flag = alerted[id] == true ? ' - ALERTING' : ''
        "${dev.displayName}: last seen ${ageStr}${flag}"
    }
    return lines.join('<br>')
}
