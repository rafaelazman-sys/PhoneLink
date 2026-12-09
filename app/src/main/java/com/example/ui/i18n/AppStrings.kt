package com.example.ui.i18n

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.model.CallDirection
import com.example.model.SyncStatus

enum class AppLanguage(val code: String, val nativeName: String) {
    EN("en", "English"),
    SL("sl", "Slovenščina"),
    DE("de", "Deutsch"),
    HR("hr", "Hrvatski");

    companion object {
        fun fromCode(code: String?): AppLanguage = when (code?.trim()?.lowercase()) {
            "sl" -> SL
            "de" -> DE
            "hr" -> HR
            else -> EN
        }
    }
}

enum class DataViewLayout(val code: String) {
    PORTRAIT("portrait"),
    LANDSCAPE("landscape"),
    AUTO("auto");

    companion object {
        fun fromCode(code: String?): DataViewLayout = when (code?.trim()?.lowercase()) {
            "landscape" -> LANDSCAPE
            "auto" -> AUTO
            else -> PORTRAIT
        }
    }
}

@Immutable
interface AppStrings {
    val language: AppLanguage
    // Navigation & TopBar
    val navConnection: String
    val navCalls: String
    val navEsp32: String
    val navSettings: String
    // Directions & Sync statuses
    val dirIncoming: String
    val dirMissed: String
    val dirOutgoing: String
    val syncPending: String
    val syncSending: String
    val syncSynced: String
    val syncFailed: String
    val unknownCaller: String
    // Common
    val save: String
    val cancel: String
    val close: String
    val refresh: String
    val connect: String
    val disconnect: String
    val granted: String
    val missing: String
    val enabledLabel: String
    val disabledLabel: String
    val callAction: String
    val hangupAction: String
    // Connection Screen
    val connectedPrefix: String
    val scanningEsp: String
    val connectingPrefix: String
    val disconnectedEsp: String
    val bleBridgeTitle: String
    val waitingShort: String
    val openWebUi: String
    val permissionsNeededTitle: String
    val permissionsNeededDesc: String
    val permBle: String
    val permCallLog: String
    val permPhoneState: String
    val permContacts: String
    val permCallPhone: String
    val permAnswerCalls: String
    val permSms: String
    val grantPermissions: String
    val btOffWarning: String
    val turnOn: String
    val stopScan: String
    val scanBle: String
    val syncNow: String
    val sendTestPacket: String
    val foundBleDevices: String
    val allNearbyBle: String
    val preferKlicLinkBle: String
    val allLabel: String
    val searchingKlicLink: String
    val pressScanToFind: String
    val ensureEspOn: String
    val reconnectPrefix: String
    val startScan: String
    // Calls Screen
    val callsInfoBanner: String
    val searchPlaceholder: String
    val filterAll: String
    val filterMissed: String
    val filterIncoming: String
    val filterOutgoing: String
    val filterPending: String
    val sectionActiveCalls: String
    val sectionDoneCalls: String
    val noCallPermissionTitle: String
    val noCallPermissionDesc: String
    val grantPermission: String
    val noCallsForFilter: String
    val noCallsHint: String
    val bleJsonTitle: String
    val sendToEsp: String
    val sendCallDesc: String
    // Settings Tabs & Cards
    val tabCalls: String
    val tabSms: String
    val tabWifi: String
    val tabSystem: String
    val bleAndBgTitle: String
    val autoSyncTitle: String
    val autoSyncDesc: String
    val autoReconnectTitle: String
    val autoReconnectDesc: String
    val bgServiceTitle: String
    val bgServiceDesc: String
    val directionsTitle: String
    val directionsDesc: String
    val dirCheckIncoming: String
    val dirCheckMissed: String
    val dirCheckOutgoing: String
    val viewLayoutTitle: String
    val viewLayoutDesc: String
    val layoutPortrait: String
    val layoutLandscape: String
    val layoutAuto: String
    val saveLayoutToEsp: String
    val autoDoneTitle: String
    val autoDoneDesc: String
    val autoDoneSwitch: String
    val autoDoneThresholdPrefix: String
    val saveAutoDoneBtn: String
    val webDialTitle: String
    val webDialActiveDesc: String
    val webDialMissingDesc: String
    val grantCallHangupBtn: String
    val syncEspClockBtn: String
    val languageCardTitle: String
    val languageCardDesc: String
    val phoneLangLabel: String
    val espLangLabel: String
    val syncBothLangBtn: String
    val permSummaryTitle: String
    val permBgNotif: String
    val checkPermissionsBtn: String
    // ESP32 Status & Device & WiFi & Reset Cards
    val espStatusTitle: String
    val bleConnectedPill: String
    val bleDisconnectedPill: String
    val wifiNone: String
    val ipAddressLabel: String
    val espClockTzLabel: String
    val uptimeSpiffsLabel: String
    val awaitingCallLabel: String
    val doneLabel: String
    val openIpBtn: String
    val openDnsBtn: String
    val espStatusLoadingBle: String
    val espStatusDisconnected: String
    val espWifiTitle: String
    val viaBle: String
    val viaHttp: String
    val scanEspWifiBtn: String
    val scanningEspWifi: String
    val wifiSsidLabel: String
    val wifiPassLabel: String
    val saveWifiRebootBtn: String
    val espDeviceTitle: String
    val espDeviceDesc: String
    val bleDeviceNameLabel: String
    val oledScreenLabel: String
    val oledOffLabel: String
    val tzLabel: String
    val saveDeviceRebootBtn: String
    val rebootEspNowBtn: String
    val resetTimersTitle: String
    val resetTimersDesc: String
    val resetStepPrompt: String
    val resetStepHold: String
    val resetStepRelease: String
    val resetWaitTitle: String
    val resetWaitSubZero: String
    val resetWaitSub: String
    val resetHoldTitle: String
    val resetHoldSub: String
    val resetPinTitle: String
    val resetPinSub: String
    val saveResetTimersBtn: String
    val factoryResetBtn: String
    val factoryResetTitle1: String
    val factoryResetBody1: String
    val factoryResetConfirm1: String
    val factoryResetTitle2: String
    val factoryResetBody2: String
    val factoryResetConfirm2: String
    // SMS Card
    val smsCardTitle: String
    val smsCardDesc: String
    val smsPermWarning: String
    val smsGrantPermBtn: String
    val smsEnableTitle: String
    val smsEnableDesc: String
    val smsTargetLabel: String
    val smsIncludeSenderTitle: String
    val smsIncludeSenderDesc: String
    val smsFilterLabel: String
    val smsFilterPlaceholder: String
    val smsUnsavedNote: String
    val smsSaveBtn: String
    val smsTestBtn: String
    val smsRecentLogsTitle: String
    // ESP32 Setup screen
    val openEspWebTitle: String
    val openEspWebDesc: String
    val espAddrInputLabel: String
    val openInBrowserBtn: String
    val dnsReadBtn: String
    val firmwareCardTitle: String
    val showCodeBtn: String
    val hideCodeBtn: String
    val copyBtn: String
    val saveFileBtn: String
    val shareBtn: String
    val fileSavedToast: String
    val fileCopiedToast: String
    val linesWord: String
    // Runtime status messages
    val msgInvalidPhone: String
    val msgDialingPrefix: String
    val msgDialNotificationPrefix: String
    val msgDialGrantNeeded: String
    val msgHangupRequiresAndroid9: String
    val msgHangupPermMissing: String
    val msgCallEnded: String
    val msgNoActiveCall: String
    val msgSmsNoSendPerm: String
    val msgSmsNoTarget: String
    val msgSmsLoopBlocked: String
    val msgSmsForwardedTo: String
    val msgSmsSendError: String
    // Background, BLE, Notifications, Sync & ViewModel messages
    val hiddenNumber: String
    val smsFromPrefix: String
    val testSmsBody: String
    val testSmsWebBody: String
    val testSmsWebMissingNum: String
    val testSmsWebMissingShort: String
    val notConfiguredShort: String
    val testCallerName: String
    val notifServiceStarting: String
    val notifServiceConnected: String
    val notifServiceConnecting: String
    val notifServiceScanning: String
    val notifServiceError: String
    val notifServiceWaiting: String
    val notifDialChannelName: String
    val notifDialTitle: String
    val notifDialTapPrefix: String
    val bleNotSupported: String
    val bleDisabledError: String
    val bleMissingScanPerm: String
    val bleScannerUnavailable: String
    val bleScanningDevices: String
    val bleScanFinished: String
    val bleScanFailed: String
    val bleAutoSearching: String
    val bleMissingConnectPerm: String
    val bleInvalidMac: String
    val bleConnectedMtuReq: String
    val bleEspRebootingLog: String
    val bleDisconnectedStatus: String
    val bleMtuDiscovering: String
    val bleGattDiscoveryError: String
    val bleNoServiceError: String
    val bleGattReady: String
    val bleOldFirmwareWarn: String
    val bleCccdWarn: String
    val bleAckFallback: String
    val bleWebDialLog: String
    val bleWebHangupLog: String
    val bleWebTestSmsLog: String
    val blePacketSentLog: String
    val blePacketErrorLog: String
    val bleWifiTimeoutMsg: String
    val bleClockSyncedLog: String
    val bleUnknownDevice: String
    val syncConnectEspFirst: String
    val syncAllSynced: String
    val syncSyncedCount: String
    val syncTransferFailed: String
    val syncEspNotConnected: String
    val syncSingleCallSent: String
    val syncSingleCallError: String
    val syncSmsWebUpdatedOn: String
    val syncSmsWebUpdatedOff: String
    val bgServicePendingPerm: String
    val autoDoneSavedBoth: String
    val autoDoneSavedEsp: String
    val savedLocalEspUnreachable: String
    val wifiScanningBle: String
    val wifiOldFirmwareMsg: String
    val wifiNoneFound: String
    val wifiFoundCount: String
    val wifiScanFailed: String
    val wifiEnterSsid: String
    val wifiSentReboot: String
    val wifiSaveFailed: String
    val wifiSavedFallback: String
    val deviceSavedReboot: String
    val deviceSavedHttp: String
    val deviceSaveFailed: String
    val espRebootingMsg: String
    val espConnectBleReboot: String
    val statusRefreshed: String
    val resetTimersSavedReboot: String
    val resetTimersSavedHttp: String
    val savedLocalNeedLink: String
    val smsEnterTarget: String
    val smsSavedReboot: String
    val smsSavedHttp: String
    val smsSavedLocalOnly: String
    val settingsReadSuccess: String
    val settingsReadFailed: String
    val factoryResetSent: String
    val factoryResetRunning: String
    val factoryResetFailed: String
    val firmwareLoadError: String
    val noResponseShort: String
    val noConnectionShort: String
    val checkConnShort: String
    // Ringing, Always-Awake, Hardware LED/USB & Email USB HTML Export
    val callRinging: String
    val keepAwakeTitle: String
    val keepAwakeSubtitle: String
    val batteryOptTitle: String
    val batteryOptIgnored: String
    val batteryOptNotIgnored: String
    val btnIgnoreBatteryOpt: String
    val espNoSleepLabel: String
    val espNoSleepDesc: String
    val espLedPinLabel: String
    val espLedPinHint: String
    val espLedActiveLowLabel: String
    val espLedHeartbeatLabel: String
    val saveHardwareSettings: String
    val hardwareSavedMsg: String
    val hardwareSaveFailedMsg: String
    val usbSerialStatus: String
    val usbConnected: String
    val usbDisconnected: String
    val sendUsbHtmlEmail: String
    val sendUsbHtmlEmailTitle: String
    val sendUsbHtmlEmailDesc: String
    val usbHtmlEmailSubject: String
    val usbHtmlEmailBody: String
    val usbHtmlExportError: String

    fun directionLabel(dir: CallDirection): String = when (dir) {
        CallDirection.INCOMING -> dirIncoming
        CallDirection.MISSED -> dirMissed
        CallDirection.OUTGOING -> dirOutgoing
    }

    fun syncStatusLabel(status: SyncStatus): String = when (status) {
        SyncStatus.PENDING -> syncPending
        SyncStatus.SENDING -> syncSending
        SyncStatus.SYNCED -> syncSynced
        SyncStatus.FAILED -> syncFailed
    }
}

object AppStringsCatalog {
    val English: AppStrings = object : AppStrings {
        override val language = AppLanguage.EN
        override val navConnection = "Connection"
        override val navCalls = "Calls"
        override val navEsp32 = "ESP32 & Web"
        override val navSettings = "Settings"
        override val dirIncoming = "Incoming"
        override val dirMissed = "Missed"
        override val dirOutgoing = "Outgoing"
        override val syncPending = "Pending sync"
        override val syncSending = "Sending..."
        override val syncSynced = "Sent to ESP32"
        override val syncFailed = "Sync error"
        override val unknownCaller = "Unknown"
        override val save = "Save"
        override val cancel = "Cancel"
        override val close = "Close"
        override val refresh = "Refresh"
        override val connect = "Connect"
        override val disconnect = "Disconnect"
        override val granted = "Granted"
        override val missing = "Missing"
        override val enabledLabel = "Enabled"
        override val disabledLabel = "Disabled"
        override val callAction = "Call"
        override val hangupAction = "Hang up"
        override val connectedPrefix = "Connected:"
        override val scanningEsp = "Scanning ESP32-C3..."
        override val connectingPrefix = "Connecting to"
        override val disconnectedEsp = "Not connected to ESP32-C3"
        override val bleBridgeTitle = "BLE Call Bridge → ESP32-C3"
        override val waitingShort = "Pending"
        override val openWebUi = "Open Web UI"
        override val permissionsNeededTitle = "Required permissions"
        override val permissionsNeededDesc = "Grant system permissions for call detection, caller ID, SMS forwarding, and BLE sync:"
        override val permBle = "Bluetooth BLE (scan & connect)"
        override val permCallLog = "Call Log (incoming, missed, outgoing)"
        override val permPhoneState = "Phone State (call end & active state)"
        override val permContacts = "Contacts (caller name lookup)"
        override val permCallPhone = "Click-to-Call from Web UI (CALL_PHONE)"
        override val permAnswerCalls = "Hang up call from Web UI (ANSWER_PHONE_CALLS)"
        override val permSms = "SMS Forwarding (RECEIVE / READ / SEND SMS)"
        override val grantPermissions = "Grant permissions"
        override val btOffWarning = "Bluetooth is off. Enable Bluetooth to connect to ESP32-C3."
        override val turnOn = "Turn on"
        override val stopScan = "Stop"
        override val scanBle = "Scan BLE"
        override val syncNow = "Sync now"
        override val sendTestPacket = "Send test packet to ESP32 (verify table)"
        override val foundBleDevices = "Found BLE devices"
        override val allNearbyBle = "Showing all nearby BLE devices"
        override val preferKlicLinkBle = "Prioritizing KlicLink / ESP32-C3 devices"
        override val allLabel = "All"
        override val searchingKlicLink = "Searching for KlicLink-ESP32C3 devices..."
        override val pressScanToFind = "Tap 'Scan BLE' to find ESP32-C3"
        override val ensureEspOn = "Make sure ESP32-C3 is powered on and advertising BLE."
        override val reconnectPrefix = "Reconnect:"
        override val startScan = "Start scan"
        override val callsInfoBanner = "The phone sends calls to ESP32-C3 over BLE. Active (pending) and completed calls also mirror live to the ESP32 Web UI."
        override val searchPlaceholder = "Search number or name..."
        override val filterAll = "All"
        override val filterMissed = "Missed"
        override val filterIncoming = "Incoming"
        override val filterOutgoing = "Outgoing"
        override val filterPending = "Pending"
        override val sectionActiveCalls = "Active calls (pending)"
        override val sectionDoneCalls = "Done (synced)"
        override val noCallPermissionTitle = "Missing Call Log permission"
        override val noCallPermissionDesc = "Grant Call Log access to automatically sync calls to ESP32-C3."
        override val grantPermission = "Grant permission"
        override val noCallsForFilter = "No calls match the selected filter."
        override val noCallsHint = "Incoming, missed, or outgoing calls will appear here and sync to ESP32 automatically."
        override val bleJsonTitle = "BLE JSON packet for ESP32"
        override val sendToEsp = "Send to ESP32"
        override val sendCallDesc = "Send call to ESP32"
        override val tabCalls = "Calls"
        override val tabSms = "SMS"
        override val tabWifi = "ESP32 WiFi"
        override val tabSystem = "System"
        override val bleAndBgTitle = "BLE sync & background service"
        override val autoSyncTitle = "Auto-sync after call"
        override val autoSyncDesc = "Automatically sends call data to ESP32-C3 when a call ends"
        override val autoReconnectTitle = "Auto-reconnect BLE"
        override val autoReconnectDesc = "Reconnects automatically after disconnect or ESP32 reboot"
        override val bgServiceTitle = "Persistent background service"
        override val bgServiceDesc = "Keeps running after reboot, app switch, and screen lock"
        override val directionsTitle = "Call types to send to ESP32"
        override val directionsDesc = "Choose which calls are forwarded to the ESP32-C3 call table."
        override val dirCheckIncoming = "Incoming calls"
        override val dirCheckMissed = "Missed calls"
        override val dirCheckOutgoing = "Outgoing calls"
        override val viewLayoutTitle = "Data View Layout"
        override val viewLayoutDesc = "Choose how active and completed calls are arranged (syncs to ESP32 Web UI)."
        override val layoutPortrait = "Portrait (Active top, Done bottom)"
        override val layoutLandscape = "Side-by-side (2 columns)"
        override val layoutAuto = "Auto (by screen width)"
        override val saveLayoutToEsp = "Save layout (Phone + ESP32)"
        override val autoDoneTitle = "Auto-mark done by call duration"
        override val autoDoneDesc = "Any call lasting longer than the threshold (1 s to 5 min) is automatically marked done on ESP32."
        override val autoDoneSwitch = "Auto-check long calls as done"
        override val autoDoneThresholdPrefix = "Duration threshold:"
        override val saveAutoDoneBtn = "Save threshold (Phone + ESP32)"
        override val webDialTitle = "Call & Hang up from Web UI"
        override val webDialActiveDesc = "Active: You can place a call and hang up using the same toggle button in the Web UI or Calls tab."
        override val webDialMissingDesc = "Grant CALL_PHONE and ANSWER_PHONE_CALLS to place and hang up calls remotely."
        override val grantCallHangupBtn = "Grant call & hang-up permissions"
        override val syncEspClockBtn = "Sync ESP32 clock via BLE"
        override val languageCardTitle = "Language (Phone & ESP32)"
        override val languageCardDesc = "Select interface language for the phone app and the ESP32-C3 Web/OLED UI (default: English)."
        override val phoneLangLabel = "Phone app language"
        override val espLangLabel = "ESP32 Web & OLED language"
        override val syncBothLangBtn = "Apply phone language to ESP32"
        override val permSummaryTitle = "Phone permissions status"
        override val permBgNotif = "Background service notifications"
        override val checkPermissionsBtn = "Check / grant permissions"
        override val espStatusTitle = "ESP32-C3 Device Status"
        override val bleConnectedPill = "BLE: Connected"
        override val bleDisconnectedPill = "BLE: Disconnected"
        override val wifiNone = "WiFi: Not connected"
        override val ipAddressLabel = "IP Address"
        override val espClockTzLabel = "ESP32 Time & TZ"
        override val uptimeSpiffsLabel = "Uptime / SPIFFS"
        override val awaitingCallLabel = "Pending"
        override val doneLabel = "Done"
        override val openIpBtn = "Open IP"
        override val openDnsBtn = "Open DNS"
        override val espStatusLoadingBle = "Fetching detailed status from ESP32-C3... Tap refresh to retry."
        override val espStatusDisconnected = "ESP32-C3 is not connected. Connect via BLE or enter IP and refresh."
        override val espWifiTitle = "ESP32-C3 WiFi Settings"
        override val viaBle = "Via BLE"
        override val viaHttp = "Via HTTP"
        override val scanEspWifiBtn = "Scan WiFi networks on ESP32"
        override val scanningEspWifi = "ESP32 is scanning WiFi..."
        override val wifiSsidLabel = "WiFi Network Name (SSID)"
        override val wifiPassLabel = "WiFi Password"
        override val saveWifiRebootBtn = "Save WiFi & reboot ESP32"
        override val espDeviceTitle = "Device, DNS, OLED & Timezone"
        override val espDeviceDesc = "Saving writes configuration to ESP32-C3 and restarts the board with the new values."
        override val bleDeviceNameLabel = "BLE device name"
        override val oledScreenLabel = "OLED display on C3:"
        override val oledOffLabel = "Disabled"
        override val tzLabel = "Timezone (auto DST):"
        override val saveDeviceRebootBtn = "Save & reboot ESP32"
        override val rebootEspNowBtn = "Reboot ESP32-C3 now"
        override val resetTimersTitle = "Boot Reset Timers (OLED countdown)"
        override val resetTimersDesc = "On reboot, OLED prompts when to press the button, counts down hold seconds, and wipes memory/settings on release."
        override val resetStepPrompt = "1. Prompt"
        override val resetStepHold = "2. Hold"
        override val resetStepRelease = "3. Release"
        override val resetWaitTitle = "Wait for button at boot"
        override val resetWaitSubZero = "0 s = boot reset prompt disabled"
        override val resetWaitSub = "Seconds OLED waits for press (default 3 s)"
        override val resetHoldTitle = "Button hold countdown"
        override val resetHoldSub = "Seconds to hold before release prompt (default 5 s)"
        override val resetPinTitle = "Reset button GPIO pin"
        override val resetPinSub = "Standard BOOT button on ESP32-C3 is GPIO 9"
        override val saveResetTimersBtn = "Save timers & reboot ESP32"
        override val factoryResetBtn = "Factory reset ESP32 & wipe memory"
        override val factoryResetTitle1 = "Confirm 1/2: Factory reset?"
        override val factoryResetBody1 = "This will erase saved WiFi credentials, all settings, and all CSV call logs in ESP32-C3 SPIFFS memory. Continue?"
        override val factoryResetConfirm1 = "Continue (1/2)"
        override val factoryResetTitle2 = "Final warning (2/2): Are you sure?"
        override val factoryResetBody2 = "All stored data and logs on ESP32-C3 will be PERMANENTLY deleted and the device will reboot. This cannot be undone."
        override val factoryResetConfirm2 = "YES, ERASE ALL (2/2)"
        override val smsCardTitle = "Incoming SMS Forwarding"
        override val smsCardDesc = "Automatically forwards incoming SMS messages to the target phone number. Syncs with ESP32-C3 Web UI."
        override val smsPermWarning = "Grant RECEIVE_SMS, READ_SMS and SEND_SMS permissions to enable automatic SMS forwarding."
        override val smsGrantPermBtn = "Grant SMS permissions"
        override val smsEnableTitle = "Enable SMS forwarding"
        override val smsEnableDesc = "Automatically forward incoming SMS to target number"
        override val smsTargetLabel = "Target phone number"
        override val smsIncludeSenderTitle = "Include sender in SMS"
        override val smsIncludeSenderDesc = "Prepends original sender name and number"
        override val smsFilterLabel = "Keyword or number filter (optional)"
        override val smsFilterPlaceholder = "e.g. code, invoice, +38640 (empty = all SMS)"
        override val smsUnsavedNote = "Unsaved changes — tap Save below so incoming SMS use these settings."
        override val smsSaveBtn = "Save SMS settings (Phone + ESP32)"
        override val smsTestBtn = "Send test SMS to target number"
        override val smsRecentLogsTitle = "Recent forwarded SMS messages:"
        override val openEspWebTitle = "Open ESP32-C3 Web Interface"
        override val openEspWebDesc = "The C3 OLED shows its IP address and mDNS hostname. Set up WiFi via BLE in Settings → ESP32 WiFi."
        override val espAddrInputLabel = "ESP32-C3 IP or DNS address"
        override val openInBrowserBtn = "Open in browser"
        override val dnsReadBtn = "DNS / Read"
        override val firmwareCardTitle = "ESP32-C3 Firmware Source"
        override val showCodeBtn = "Show code"
        override val hideCodeBtn = "Hide code"
        override val copyBtn = "Copy"
        override val saveFileBtn = "Save file"
        override val shareBtn = "Share"
        override val fileSavedToast = "%s saved!"
        override val fileCopiedToast = "%s copied"
        override val linesWord = "lines"
        override val msgInvalidPhone = "Invalid phone number from Web UI."
        override val msgDialingPrefix = "Calling from Web UI:"
        override val msgDialNotificationPrefix = "Call prepared in notification:"
        override val msgDialGrantNeeded = "Number ready (grant CALL_PHONE permission for instant dialing):"
        override val msgHangupRequiresAndroid9 = "Ending a call requires Android 9 or newer."
        override val msgHangupPermMissing = "Grant ANSWER_PHONE_CALLS in Settings to hang up from Web UI."
        override val msgCallEnded = "Call ended."
        override val msgNoActiveCall = "No active call to end."
        override val msgSmsNoSendPerm = "Missing SEND_SMS permission."
        override val msgSmsNoTarget = "Target SMS phone number is not configured."
        override val msgSmsLoopBlocked = "Loop protection: sender matches target number."
        override val msgSmsForwardedTo = "SMS forwarded to"
        override val msgSmsSendError = "SMS send error:"
        override val hiddenNumber = "Private number"
        override val smsFromPrefix = "SMS from"
        override val testSmsBody = "Test message from KlicLink app."
        override val testSmsWebBody = "Test message from KlicLink ESP32 Web UI."
        override val testSmsWebMissingNum = "Test SMS from web not sent — target number missing."
        override val testSmsWebMissingShort = "Missing target phone number for test SMS."
        override val notConfiguredShort = "(not set)"
        override val testCallerName = "Test Caller"
        override val notifServiceStarting = "Connection & call monitor active"
        override val notifServiceConnected = "Connected to %s (MTU %d)"
        override val notifServiceConnecting = "Connecting to %s..."
        override val notifServiceScanning = "Scanning for ESP32-C3..."
        override val notifServiceError = "BLE error: %s"
        override val notifServiceWaiting = "Waiting for BLE connection to ESP32-C3"
        override val notifDialChannelName = "Web UI Dialing"
        override val notifDialTitle = "Call from ESP32 Web UI"
        override val notifDialTapPrefix = "Tap to call:"
        override val bleNotSupported = "This device does not support Bluetooth Low Energy."
        override val bleDisabledError = "Turn on Bluetooth on your phone."
        override val bleMissingScanPerm = "Missing permission to scan BLE devices."
        override val bleScannerUnavailable = "BLE scanner unavailable."
        override val bleScanningDevices = "Scanning for ESP32-C3 devices..."
        override val bleScanFinished = "Scan complete (%d devices)"
        override val bleScanFailed = "BLE scan error (code %d)."
        override val bleAutoSearching = "Auto-searching for KlicLink ESP32-C3..."
        override val bleMissingConnectPerm = "Missing BLUETOOTH_CONNECT permission."
        override val bleInvalidMac = "Invalid MAC address: %s"
        override val bleConnectedMtuReq = "Connected, requesting MTU 512..."
        override val bleEspRebootingLog = "ESP32 is rebooting with new settings..."
        override val bleDisconnectedStatus = "BLE connection closed (status %d)"
        override val bleMtuDiscovering = "MTU=%d, discovering services..."
        override val bleGattDiscoveryError = "GATT service discovery failed (%d)"
        override val bleNoServiceError = "Device does not expose KlicLink GATT service."
        override val bleGattReady = "KlicLink GATT ready (MTU %d)"
        override val bleOldFirmwareWarn = "Warning: older ESP32 firmware without WiFi/Config BLE"
        override val bleCccdWarn = "Warning: config CCCD notification subscription not confirmed"
        override val bleAckFallback = "Settings saved on ESP32."
        override val bleWebDialLog = "Call from Web UI: %s"
        override val bleWebHangupLog = "Hang up from Web UI"
        override val bleWebTestSmsLog = "Test SMS requested from Web UI"
        override val blePacketSentLog = "Sent to ESP32 (%d B)"
        override val blePacketErrorLog = "Failed to send BLE packet"
        override val bleWifiTimeoutMsg = "WiFi scan timed out with no response from ESP32. Ensure updated esp32_c3_kliclink.ino is flashed."
        override val bleClockSyncedLog = "ESP32-C3 clock synchronized"
        override val bleUnknownDevice = "Unknown BLE device"
        override val syncConnectEspFirst = "Connect ESP32-C3 via BLE first."
        override val syncAllSynced = "All calls are already synced with ESP32."
        override val syncSyncedCount = "Synced %d calls to ESP32-C3."
        override val syncTransferFailed = "Transfer to ESP32-C3 failed."
        override val syncEspNotConnected = "ESP32-C3 is not connected."
        override val syncSingleCallSent = "Call (%s) sent to ESP32-C3."
        override val syncSingleCallError = "Error sending call."
        override val syncSmsWebUpdatedOn = "SMS forwarding updated from Web UI (ENABLED)."
        override val syncSmsWebUpdatedOff = "SMS forwarding updated from Web UI (DISABLED)."
        override val bgServicePendingPerm = "Background service will start right after Bluetooth permission is granted."
        override val autoDoneSavedBoth = "Auto-done (%s) saved to phone and ESP32."
        override val autoDoneSavedEsp = "Auto-done saved to ESP32 (%s)."
        override val savedLocalEspUnreachable = "Saved locally on phone (ESP32 unreachable)."
        override val wifiScanningBle = "ESP32-C3 is scanning nearby WiFi networks via BLE..."
        override val wifiOldFirmwareMsg = "ESP32 has older firmware without BLE WiFi service — update esp32_c3_kliclink.ino."
        override val wifiNoneFound = "ESP32 found no nearby WiFi networks (%s)."
        override val wifiFoundCount = "Found %d WiFi networks (%s)"
        override val wifiScanFailed = "WiFi scan failed: connect ESP32-C3 via BLE first (%s)"
        override val wifiEnterSsid = "Enter WiFi network name (SSID)."
        override val wifiSentReboot = "WiFi '%s' sent to ESP32-C3 — rebooting..."
        override val wifiSaveFailed = "Saving WiFi failed (%s): %s"
        override val wifiSavedFallback = "WiFi saved on ESP32-C3."
        override val deviceSavedReboot = "Device settings (%s.local) saved — rebooting ESP32..."
        override val deviceSavedHttp = "Device settings saved on ESP32 (%s)."
        override val deviceSaveFailed = "Saving device settings failed (%s): %s"
        override val espRebootingMsg = "ESP32-C3 is rebooting..."
        override val espConnectBleReboot = "Connect ESP32 via BLE to reboot from the phone (%s)."
        override val statusRefreshed = "Status refreshed (%s)."
        override val resetTimersSavedReboot = "Timers (%ds/%ds, GPIO%d) saved — rebooting ESP32..."
        override val resetTimersSavedHttp = "Reset timers saved on ESP32 (%s)."
        override val savedLocalNeedLink = "Saved locally on phone; connect BLE or WiFi (%s) to push to ESP32."
        override val smsEnterTarget = "Enter a target phone number for SMS forwarding."
        override val smsSavedReboot = "SMS forwarding saved — rebooting ESP32..."
        override val smsSavedHttp = "SMS forwarding saved on phone and ESP32 (%s)."
        override val smsSavedLocalOnly = "SMS settings saved on phone (connect BLE or WiFi to sync with ESP32)."
        override val settingsReadSuccess = "Settings & status read from ESP32 (%s)"
        override val settingsReadFailed = "Failed to read from %s: %s"
        override val factoryResetSent = "Factory reset & memory wipe command sent to ESP32."
        override val factoryResetRunning = "ESP32-C3 is resetting settings and clearing memory..."
        override val factoryResetFailed = "Factory reset failed: %s"
        override val firmwareLoadError = "// Failed to load %s"
        override val noResponseShort = "no response"
        override val noConnectionShort = "no connection"
        override val checkConnShort = "check connection"
        override val callRinging = "Ringing"
        override val keepAwakeTitle = "Keep app awake (No sleep)"
        override val keepAwakeSubtitle = "Holds a partial wake lock in background so BLE and ringing alerts never delay"
        override val batteryOptTitle = "Battery optimization"
        override val batteryOptIgnored = "Unrestricted — Android will not sleep KlicLink in background"
        override val batteryOptNotIgnored = "Restricted — Android may throttle or pause background BLE"
        override val btnIgnoreBatteryOpt = "Allow unrestricted battery"
        override val espNoSleepLabel = "ESP32 Always-Awake (No Wi-Fi Sleep)"
        override val espNoSleepDesc = "Disables ESP32 modem sleep for instant BLE, HTTP & USB response"
        override val espLedPinLabel = "Status LED GPIO pin (-1 = off)"
        override val espLedPinHint = "ESP32-C3 SuperMini onboard blue LED is GPIO 8"
        override val espLedActiveLowLabel = "Active-LOW LED logic"
        override val espLedHeartbeatLabel = "Healthy LED heartbeat flash"
        override val saveHardwareSettings = "Save LED & power settings"
        override val hardwareSavedMsg = "ESP32 LED & power settings saved (%s)."
        override val hardwareSaveFailedMsg = "Failed to save hardware settings on %s: %s"
        override val usbSerialStatus = "USB Web Serial"
        override val usbConnected = "USB: Connected"
        override val usbDisconnected = "USB: Idle"
        override val sendUsbHtmlEmail = "Send USB interface via Email (HTML)"
        override val sendUsbHtmlEmailTitle = "Wired USB PC Interface (No Wi-Fi needed)"
        override val sendUsbHtmlEmailDesc = "Exports offline kliclink_usb.html so you can open it in Chrome/Edge on a PC over USB cable."
        override val usbHtmlEmailSubject = "KlicLink USB Web Serial Interface (kliclink_usb.html)"
        override val usbHtmlEmailBody = "Open the attached kliclink_usb.html file in Chrome or Edge on your PC and connect the ESP32-C3 via USB."
        override val usbHtmlExportError = "Failed to prepare USB HTML attachment: %s"
    }

    val Slovenian: AppStrings = object : AppStrings {
        override val language = AppLanguage.SL
        override val navConnection = "Povezava"
        override val navCalls = "Klici"
        override val navEsp32 = "ESP32 & WWW"
        override val navSettings = "Nastavitve"
        override val dirIncoming = "Prejet"
        override val dirMissed = "Zgrešen"
        override val dirOutgoing = "Narejen"
        override val syncPending = "Čaka na prenos"
        override val syncSending = "Pošiljanje..."
        override val syncSynced = "Poslano na ESP32"
        override val syncFailed = "Napaka prenosa"
        override val unknownCaller = "Neznan"
        override val save = "Shrani"
        override val cancel = "Prekliči"
        override val close = "Zapri"
        override val refresh = "Osveži"
        override val connect = "Poveži"
        override val disconnect = "Prekini"
        override val granted = "Odobreno"
        override val missing = "Manjka"
        override val enabledLabel = "Vklopljeno"
        override val disabledLabel = "Izklopljeno"
        override val callAction = "Pokliči"
        override val hangupAction = "Prekini"
        override val connectedPrefix = "Povezano:"
        override val scanningEsp = "Iskanje ESP32-C3..."
        override val connectingPrefix = "Povezovanje z"
        override val disconnectedEsp = "Ni povezave z ESP32-C3"
        override val bleBridgeTitle = "BLE most za klice → ESP32-C3"
        override val waitingShort = "Čaka"
        override val openWebUi = "Odpri WWW vmesnik"
        override val permissionsNeededTitle = "Potrebna dovoljenja za delovanje"
        override val permissionsNeededDesc = "Za zaznavo klicev, imena klicatelja, SMS posredovanje in BLE prenos potrdite dovoljenja:"
        override val permBle = "Bluetooth BLE (iskanje & povezava)"
        override val permCallLog = "Dnevnik klicev (prejeti, zgrešeni, narejeni)"
        override val permPhoneState = "Stanje telefona (zaznava klica)"
        override val permContacts = "Imenik (ime klicatelja)"
        override val permCallPhone = "Klicanje s spletnega vmesnika (CALL_PHONE)"
        override val permAnswerCalls = "Prekinitev klica s spleta (ANSWER_PHONE_CALLS)"
        override val permSms = "Posredovanje SMS sporočil (RECEIVE/READ/SEND_SMS)"
        override val grantPermissions = "Odobri dovoljenja"
        override val btOffWarning = "Bluetooth je izklopljen. Vklopite ga za povezavo z ESP32-C3."
        override val turnOn = "Vklopi"
        override val stopScan = "Ustavi"
        override val scanBle = "Skeniraj BLE"
        override val syncNow = "Sinhroniziraj"
        override val sendTestPacket = "Pošlji testni paket na ESP32 (preverjanje tabele)"
        override val foundBleDevices = "Najdene BLE naprave"
        override val allNearbyBle = "Prikazane vse bližnje BLE naprave"
        override val preferKlicLinkBle = "Prednostno KlicLink / ESP32-C3 naprave"
        override val allLabel = "Vse"
        override val searchingKlicLink = "Iščem naprave KlicLink-ESP32C3..."
        override val pressScanToFind = "Pritisnite 'Skeniraj BLE' za iskanje ESP32-C3"
        override val ensureEspOn = "Prepričajte se, da je ESP32-C3 vklopljen in oddaja KlicLink BLE storitev."
        override val reconnectPrefix = "Ponovno poveži:"
        override val startScan = "Začni iskanje"
        override val callsInfoBanner = "Telefon pošlje klice na ESP32-C3 preko BLE. Aktivni in opravljeni klici se v živo prikazujejo tudi na ESP32 WWW vmesniku."
        override val searchPlaceholder = "Išči številko ali ime..."
        override val filterAll = "Vsi"
        override val filterMissed = "Zgrešeni"
        override val filterIncoming = "Prejeti"
        override val filterOutgoing = "Narejeni"
        override val filterPending = "Čakajoči"
        override val sectionActiveCalls = "Aktualni klici (čakajoči)"
        override val sectionDoneCalls = "Opravljeno (poslano)"
        override val noCallPermissionTitle = "Ni dovoljenja za branje klicev"
        override val noCallPermissionDesc = "Odobrite dostop do dnevnika klicev za samodejno pošiljanje na ESP32-C3."
        override val grantPermission = "Odobri dovoljenje"
        override val noCallsForFilter = "Ni klicev za izbrani filter."
        override val noCallsHint = "Ko prejmete ali opravite klic, se prikaže tukaj in se samodejno prenese na ESP32."
        override val bleJsonTitle = "BLE JSON paket za ESP32"
        override val sendToEsp = "Pošlji na ESP32"
        override val sendCallDesc = "Pošlji klic na ESP32"
        override val tabCalls = "Klici"
        override val tabSms = "SMS"
        override val tabWifi = "ESP32 WiFi"
        override val tabSystem = "Sistem"
        override val bleAndBgTitle = "BLE prenos in stalno delovanje"
        override val autoSyncTitle = "Samodejni prenos po klicu"
        override val autoSyncDesc = "Takoj po končanem klicu pošlje podatke na ESP32-C3"
        override val autoReconnectTitle = "Samodejna ponovna povezava"
        override val autoReconnectDesc = "Ob prekinitvi ali restartu ESP32 samodejno ponovno poveže BLE"
        override val bgServiceTitle = "Stalna storitev v ozadju"
        override val bgServiceDesc = "Deluje ob zagonu telefona, zamenjavi aplikacij in zaklenjenem zaslonu"
        override val directionsTitle = "Vrste klicev za pošiljanje na ESP32"
        override val directionsDesc = "Izberite katere klice naj aplikacija posreduje v tabelo na ESP32-C3."
        override val dirCheckIncoming = "Prejeti klici (Incoming)"
        override val dirCheckMissed = "Zgrešeni klici (Missed)"
        override val dirCheckOutgoing = "Narejeni klici (Outgoing)"
        override val viewLayoutTitle = "Pogled podatkov (Pokončni / Vzporedni)"
        override val viewLayoutDesc = "Prilagodi razpored tabel: pokončni prikaže aktualne klice zgoraj in opravljene spodaj."
        override val layoutPortrait = "Pokončni (Aktualni zgoraj, Opravljeno spodaj)"
        override val layoutLandscape = "Vzporedno (2 stolpca)"
        override val layoutAuto = "Samodejno (glede na širino)"
        override val saveLayoutToEsp = "Shrani pogled (Telefon + ESP32)"
        override val autoDoneTitle = "Samodejno opravljeno po trajanju klica"
        override val autoDoneDesc = "Vsak klic, ki traja dlje od nastavljenega praga (1 s do 5 min), se v tabeli na ESP32 samodejno označi kot opravljen."
        override val autoDoneSwitch = "Samodejno odkljukaj dolge klice"
        override val autoDoneThresholdPrefix = "Prag trajanja:"
        override val saveAutoDoneBtn = "Shrani prag (Telefon + ESP32)"
        override val webDialTitle = "Klicanje in prekinitev z enim gumbom"
        override val webDialActiveDesc = "Aktivno: Z istim gumbom lahko sprožite klic in ga nato prekinete tako na telefonu kot v spletnem vmesniku."
        override val webDialMissingDesc = "Za klicanje in prekinitev odobrite dovoljenji CALL_PHONE in ANSWER_PHONE_CALLS."
        override val grantCallHangupBtn = "Odobri dovoljenja za klic in prekinitev"
        override val syncEspClockBtn = "Sinhroniziraj uro ESP32 preko BLE"
        override val languageCardTitle = "Jezik (Telefon in ESP32)"
        override val languageCardDesc = "Izberite jezik aplikacije na telefonu ter jezik spletnega vmesnika in OLED zaslona na ESP32-C3."
        override val phoneLangLabel = "Jezik aplikacije na telefonu"
        override val espLangLabel = "Jezik na ESP32 (Web & OLED)"
        override val syncBothLangBtn = "Uporabi jezik telefona tudi na ESP32"
        override val permSummaryTitle = "Pregled dovoljenj telefona"
        override val permBgNotif = "Obvestila storitve v ozadju"
        override val checkPermissionsBtn = "Preveri / odobri dovoljenja"
        override val espStatusTitle = "Status ESP32-C3 naprave"
        override val bleConnectedPill = "BLE: Povezano"
        override val bleDisconnectedPill = "BLE: Prekinjeno"
        override val wifiNone = "WiFi: Ni povezave"
        override val ipAddressLabel = "IP naslov"
        override val espClockTzLabel = "Ura ESP32 & Čas. pas"
        override val uptimeSpiffsLabel = "Deluje / SPIFFS"
        override val awaitingCallLabel = "Čaka klic"
        override val doneLabel = "Opravljeno"
        override val openIpBtn = "Odpri IP"
        override val openDnsBtn = "Odpri DNS"
        override val espStatusLoadingBle = "Pridobivam podroben status iz ESP32-C3... Tapnite ikono za osvežitev."
        override val espStatusDisconnected = "ESP32-C3 trenutno ni povezan. Povežite BLE ali vnesite IP / kliknite Osveži."
        override val espWifiTitle = "WiFi nastavitve na ESP32-C3"
        override val viaBle = "Preko BLE"
        override val viaHttp = "Preko HTTP"
        override val scanEspWifiBtn = "Skeniraj WiFi omrežja na ESP32"
        override val scanningEspWifi = "ESP32 skenira WiFi omrežja..."
        override val wifiSsidLabel = "Ime WiFi omrežja (SSID)"
        override val wifiPassLabel = "WiFi geslo"
        override val saveWifiRebootBtn = "Shrani WiFi in ponovno zaženi ESP32"
        override val espDeviceTitle = "Naprava, DNS, OLED & Časovni pas"
        override val espDeviceDesc = "Ob shranjevanju se nastavitve zapišejo na ESP32-C3 in se plošča samodejno ponovno zažene."
        override val bleDeviceNameLabel = "BLE ime naprave"
        override val oledScreenLabel = "OLED zaslon na ESP32-C3:"
        override val oledOffLabel = "Izklopljen"
        override val tzLabel = "Časovni pas (zimski/letni čas):"
        override val saveDeviceRebootBtn = "Shrani in ponovno zaženi ESP32"
        override val rebootEspNowBtn = "Ponovno zaženi ESP32-C3 zdaj"
        override val resetTimersTitle = "Reset ob zagonu ESP32 (OLED odštevanje)"
        override val resetTimersDesc = "Ob restartu ESP32 na OLED zaslonu obvesti, kdaj pritisnete gumb, odšteva čas držanja ter ob spustu ponastavi nastavitve."
        override val resetStepPrompt = "1. Poziv"
        override val resetStepHold = "2. Drži"
        override val resetStepRelease = "3. Spusti"
        override val resetWaitTitle = "Čakanje na pritisk ob zagonu"
        override val resetWaitSubZero = "0 s = poziv ob zagonu onemogočen"
        override val resetWaitSub = "Koliko sekund zaslon čaka na pritisk (privzeto 3 s)"
        override val resetHoldTitle = "Odštevanje držanja gumba"
        override val resetHoldSub = "Koliko sekund je treba gumb držati do poziva za spust (privzeto 5 s)"
        override val resetPinTitle = "GPIO pin gumba za reset"
        override val resetPinSub = "Standardni BOOT gumb na ESP32-C3 je GPIO 9"
        override val saveResetTimersBtn = "Shrani časovnike in zaženi ESP32"
        override val factoryResetBtn = "Ponastavi ESP32 in počisti pomnilnik"
        override val factoryResetTitle1 = "Potrditev 1/2: Tovarniška ponastavitev?"
        override val factoryResetBody1 = "To bo izbrisalo shranjeno WiFi geslo, vse nastavitve ter vse CSV dnevnike klicev na ESP32-C3. Želite nadaljevati?"
        override val factoryResetConfirm1 = "Nadaljuj (1/2)"
        override val factoryResetTitle2 = "Zadnje opozorilo (2/2): Ste res prepričani?"
        override val factoryResetBody2 = "Vsi shranjeni podatki in klici na ESP32-C3 bodo NEPOVRATNO izbrisani, naprava pa se bo ponovno zagnala."
        override val factoryResetConfirm2 = "DA, IZBRIŠI VSE (2/2)"
        override val smsCardTitle = "Posredovanje SMS sporočil"
        override val smsCardDesc = "Prejeta SMS sporočila samodejno pošlje naprej na izbrano številko. Nastavitev se sinhronizira z ESP32-C3."
        override val smsPermWarning = "Za samodejno posredovanje SMS sporočil odobrite dovoljenja RECEIVE_SMS, READ_SMS in SEND_SMS."
        override val smsGrantPermBtn = "Odobri SMS dovoljenja"
        override val smsEnableTitle = "Vklopi posredovanje SMS"
        override val smsEnableDesc = "Samodejno prepošlji dohodni SMS na ciljno številko"
        override val smsTargetLabel = "Ciljna telefonska številka"
        override val smsIncludeSenderTitle = "Vključi pošiljatelja v SMS"
        override val smsIncludeSenderDesc = "Doda ime in številko prvotnega pošiljatelja na začetek"
        override val smsFilterLabel = "Filter besed ali številk (neobvezno)"
        override val smsFilterPlaceholder = "npr. koda, račun, +38640 (prazno = vsi SMS)"
        override val smsUnsavedNote = "Neshranjene spremembe — tapnite Shrani spodaj, da začnejo veljati za dohodne SMS."
        override val smsSaveBtn = "Shrani SMS nastavitve (Telefon + ESP32)"
        override val smsTestBtn = "Pošlji testni SMS na ciljno številko"
        override val smsRecentLogsTitle = "Zadnja posredovana SMS sporočila:"
        override val openEspWebTitle = "Odpri ESP32-C3 WWW vmesnik"
        override val openEspWebDesc = "Na malem C3 OLED zaslonu sta prikazana IP naslov in DNS ime. WiFi nastavite v Nastavitve → ESP32 WiFi."
        override val espAddrInputLabel = "IP ali DNS naslov ESP32-C3"
        override val openInBrowserBtn = "Odpri v brskalniku"
        override val dnsReadBtn = "DNS / Preberi"
        override val firmwareCardTitle = "Izvorna koda ESP32-C3"
        override val showCodeBtn = "Pokaži kodo"
        override val hideCodeBtn = "Skrij kodo"
        override val copyBtn = "Kopiraj"
        override val saveFileBtn = "Shrani datoteko"
        override val shareBtn = "Deli"
        override val fileSavedToast = "%s shranjeno!"
        override val fileCopiedToast = "%s kopirano"
        override val linesWord = "vrstic"
        override val msgInvalidPhone = "Neveljavna telefonska številka s spleta."
        override val msgDialingPrefix = "Kličem:"
        override val msgDialNotificationPrefix = "Klic pripravljen v obvestilu:"
        override val msgDialGrantNeeded = "Številka pripravljena (odobrite CALL_PHONE za takojšen klic):"
        override val msgHangupRequiresAndroid9 = "Prekinitev klica zahteva Android 9 ali novejši."
        override val msgHangupPermMissing = "Za prekinitev klica odobrite dovoljenje ANSWER_PHONE_CALLS v nastavitvah."
        override val msgCallEnded = "Klic prekinjen."
        override val msgNoActiveCall = "Trenutno ni aktivnega klica za prekinitev."
        override val msgSmsNoSendPerm = "Manjka dovoljenje SEND_SMS za pošiljanje sporočil."
        override val msgSmsNoTarget = "Ciljna telefonska številka za SMS ni nastavljena."
        override val msgSmsLoopBlocked = "Zaščita pred zanko: pošiljatelj je enak ciljni številki."
        override val msgSmsForwardedTo = "SMS posredovan na"
        override val msgSmsSendError = "Napaka pošiljanja SMS:"
        override val hiddenNumber = "Skrita številka"
        override val smsFromPrefix = "SMS od"
        override val testSmsBody = "Testno sporočilo iz aplikacije KlicLink."
        override val testSmsWebBody = "Testno sporočilo iz ESP32 spletnega vmesnika KlicLink."
        override val testSmsWebMissingNum = "Testni SMS s spleta ni bil poslan — manjka ciljna številka."
        override val testSmsWebMissingShort = "Manjka ciljna telefonska številka za testni SMS."
        override val notConfiguredShort = "(ni nastavljeno)"
        override val testCallerName = "Testni Klicatelj"
        override val notifServiceStarting = "Povezovanje in nadzor klicev aktivna"
        override val notifServiceConnected = "Povezano z %s (MTU %d)"
        override val notifServiceConnecting = "Povezovanje z %s..."
        override val notifServiceScanning = "Iskanje ESP32-C3..."
        override val notifServiceError = "BLE napaka: %s"
        override val notifServiceWaiting = "Čakanje na BLE povezavo z ESP32-C3"
        override val notifDialChannelName = "Klic s spletnega vmesnika"
        override val notifDialTitle = "Klic s spletnega vmesnika ESP32"
        override val notifDialTapPrefix = "Tapnite za klic:"
        override val bleNotSupported = "Naprava ne podpira Bluetooth Low Energy."
        override val bleDisabledError = "Vklopite Bluetooth na telefonu."
        override val bleMissingScanPerm = "Manjka dovoljenje za iskanje BLE naprav."
        override val bleScannerUnavailable = "BLE skener ni na voljo."
        override val bleScanningDevices = "Iskanje ESP32-C3 naprav..."
        override val bleScanFinished = "Iskanje zaključeno (%d naprav)"
        override val bleScanFailed = "Napaka BLE iskanja (koda %d)."
        override val bleAutoSearching = "Samodejno iskanje KlicLink ESP32-C3..."
        override val bleMissingConnectPerm = "Manjka dovoljenje BLUETOOTH_CONNECT."
        override val bleInvalidMac = "Neveljaven MAC naslov: %s"
        override val bleConnectedMtuReq = "Povezano, zahtevam MTU 512..."
        override val bleEspRebootingLog = "ESP32 se ponovno zaganja z novimi nastavitvami..."
        override val bleDisconnectedStatus = "BLE povezava prekinjena (status %d)"
        override val bleMtuDiscovering = "MTU=%d, odkrivam storitve..."
        override val bleGattDiscoveryError = "Napaka pri odkrivanju GATT storitev (%d)"
        override val bleNoServiceError = "Naprava nima KlicLink GATT storitve."
        override val bleGattReady = "KlicLink GATT pripravljen (MTU %d)"
        override val bleOldFirmwareWarn = "Opozorilo: stara koda na ESP32 brez WiFi/Config BLE"
        override val bleCccdWarn = "Opozorilo: CCCD naročnina za nastavitve ni potrjena"
        override val bleAckFallback = "Nastavitve shranjene na ESP32."
        override val bleWebDialLog = "Klic s spleta: %s"
        override val bleWebHangupLog = "Prekinitev klica s spleta"
        override val bleWebTestSmsLog = "Zahteva za testni SMS s spleta"
        override val blePacketSentLog = "Poslano na ESP32 (%d B)"
        override val blePacketErrorLog = "Napaka pošiljanja BLE paketa"
        override val bleWifiTimeoutMsg = "WiFi skeniranje je poteklo brez odgovora ESP32. Preverite, da je na ESP32-C3 naložena posodobljena koda esp32_c3_kliclink.ino."
        override val bleClockSyncedLog = "Ura ESP32-C3 sinhronizirana"
        override val bleUnknownDevice = "Neznana BLE naprava"
        override val syncConnectEspFirst = "Najprej povežite ESP32-C3 preko BLE."
        override val syncAllSynced = "Vsi klici so že sinhronizirani z ESP32."
        override val syncSyncedCount = "Sinhroniziranih %d klicev na ESP32-C3."
        override val syncTransferFailed = "Prenos na ESP32-C3 ni uspel."
        override val syncEspNotConnected = "ESP32-C3 ni povezan."
        override val syncSingleCallSent = "Klic (%s) poslan na ESP32-C3."
        override val syncSingleCallError = "Napaka pri pošiljanju klica."
        override val syncSmsWebUpdatedOn = "SMS posredovanje posodobljeno s spleta (VKLOPLJENO)."
        override val syncSmsWebUpdatedOff = "SMS posredovanje posodobljeno s spleta (IZKLOPLJENO)."
        override val bgServicePendingPerm = "Stalna storitev se bo zagnala takoj po potrditvi dovoljenja za Bluetooth."
        override val autoDoneSavedBoth = "Samod. opravljeno (%s) shranjeno na telefon in ESP32."
        override val autoDoneSavedEsp = "Samod. opravljeno shranjeno na ESP32 (%s)."
        override val savedLocalEspUnreachable = "Shranjeno lokalno na telefonu (ESP32 ni dosegljiv)."
        override val wifiScanningBle = "ESP32-C3 skenira bližnja WiFi omrežja prek BLE..."
        override val wifiOldFirmwareMsg = "ESP32 ima starejšo kodo brez BLE WiFi storitve — posodobite esp32_c3_kliclink.ino."
        override val wifiNoneFound = "ESP32 ni našel bližnjih WiFi omrežij (%s)."
        override val wifiFoundCount = "Najdenih %d WiFi omrežij (%s)"
        override val wifiScanFailed = "WiFi skeniranje ni uspelo: najprej povežite ESP32-C3 preko BLE (%s)"
        override val wifiEnterSsid = "Vnesite ime WiFi omrežja (SSID)."
        override val wifiSentReboot = "WiFi '%s' poslan na ESP32-C3 — ponovni zagon..."
        override val wifiSaveFailed = "Shranjevanje WiFi ni uspelo (%s): %s"
        override val wifiSavedFallback = "WiFi shranjen na ESP32-C3."
        override val deviceSavedReboot = "Nastavitve naprave (%s.local) shranjene — ponovni zagon ESP32..."
        override val deviceSavedHttp = "Nastavitve naprave shranjene na ESP32 (%s)."
        override val deviceSaveFailed = "Shranjevanje naprave ni uspelo (%s): %s"
        override val espRebootingMsg = "ESP32-C3 se ponovno zaganja..."
        override val espConnectBleReboot = "Za ponovni zagon prek telefona povežite ESP32 preko BLE (%s)."
        override val statusRefreshed = "Status osvežen (%s)."
        override val resetTimersSavedReboot = "Časovniki (%ds/%ds, GPIO%d) shranjeni — ponovni zagon ESP32..."
        override val resetTimersSavedHttp = "Časovniki ponastavitve shranjeni na ESP32 (%s)."
        override val savedLocalNeedLink = "Shranjeno lokalno na telefonu; za prenos na ESP32 povežite BLE ali WiFi (%s)."
        override val smsEnterTarget = "Vnesite ciljno telefonsko številko za posredovanje SMS."
        override val smsSavedReboot = "SMS posredovanje shranjeno — ponovni zagon ESP32..."
        override val smsSavedHttp = "SMS posredovanje shranjeno na telefonu in ESP32 (%s)."
        override val smsSavedLocalOnly = "SMS nastavitve shranjene na telefonu (za prenos na ESP32 povežite BLE ali WiFi)."
        override val settingsReadSuccess = "Nastavitve in status prebrani z ESP32 (%s)"
        override val settingsReadFailed = "Branje z %s ni uspelo: %s"
        override val factoryResetSent = "Ukaz za ponastavitev in čiščenje pomnilnika poslan na ESP32."
        override val factoryResetRunning = "ESP32-C3 ponastavlja nastavitve in čisti pomnilnik..."
        override val factoryResetFailed = "Ponastavitev ni uspela: %s"
        override val firmwareLoadError = "// Napaka pri nalaganju %s"
        override val noResponseShort = "brez odziva"
        override val noConnectionShort = "ni povezave"
        override val checkConnShort = "preverite povezavo"
        override val callRinging = "Zvoni"
        override val keepAwakeTitle = "Ohrani aplikacijo budno (Brez spanja)"
        override val keepAwakeSubtitle = "Drži delni WakeLock v ozadju, da BLE in zvonjenje delujeta brez zamika"
        override val batteryOptTitle = "Optimizacija baterije"
        override val batteryOptIgnored = "Neomejeno — Android ne bo uspaval KlicLink v ozadju"
        override val batteryOptNotIgnored = "Omejeno — Android lahko upočasni ali zapre BLE v ozadju"
        override val btnIgnoreBatteryOpt = "Izklopi optimizacijo baterije"
        override val espNoSleepLabel = "ESP32 vedno buden (Brez Wi-Fi spanja)"
        override val espNoSleepDesc = "Onemogoči varčevanje modema na ESP32 za takojšen odziv BLE, HTTP in USB"
        override val espLedPinLabel = "GPIO pin LED lučke (-1 = izklop)"
        override val espLedPinHint = "Modra LED na ESP32-C3 SuperMini je na GPIO 8"
        override val espLedActiveLowLabel = "Aktivna-LOW LED logika"
        override val espLedHeartbeatLabel = "Utrip LED ob zdravi povezavi"
        override val saveHardwareSettings = "Shrani LED in napajanje"
        override val hardwareSavedMsg = "Nastavitve LED in napajanja shranjene na ESP32 (%s)."
        override val hardwareSaveFailedMsg = "Shranjevanje strojne opreme na %s ni uspelo: %s"
        override val usbSerialStatus = "USB serijska povezava"
        override val usbConnected = "USB: Povezano"
        override val usbDisconnected = "USB: Ni povezave"
        override val sendUsbHtmlEmail = "Pošlji USB vmesnik na e-pošto (HTML)"
        override val sendUsbHtmlEmailTitle = "Žični USB vmesnik za PC (Brez Wi-Fi)"
        override val sendUsbHtmlEmailDesc = "Izvozi samostojno datoteko kliclink_usb.html za odprtje v Chrome/Edge prek USB kabla."
        override val usbHtmlEmailSubject = "KlicLink USB Web Serial vmesnik (kliclink_usb.html)"
        override val usbHtmlEmailBody = "Priloženo datoteko kliclink_usb.html shranite na računalnik in jo odprite v Chrome ali Edge z priklopljenim ESP32-C3 prek USB."
        override val usbHtmlExportError = "Priprava USB HTML priloge ni uspela: %s"
    }

    val German: AppStrings = object : AppStrings {
        override val language = AppLanguage.DE
        override val navConnection = "Verbindung"
        override val navCalls = "Anrufe"
        override val navEsp32 = "ESP32 & Web"
        override val navSettings = "Einstellungen"
        override val dirIncoming = "Eingehend"
        override val dirMissed = "Verpasst"
        override val dirOutgoing = "Ausgehend"
        override val syncPending = "Ausstehend"
        override val syncSending = "Sende..."
        override val syncSynced = "An ESP32 gesendet"
        override val syncFailed = "Übertragungsfehler"
        override val unknownCaller = "Unbekannt"
        override val save = "Speichern"
        override val cancel = "Abbrechen"
        override val close = "Schließen"
        override val refresh = "Aktualisieren"
        override val connect = "Verbinden"
        override val disconnect = "Trennen"
        override val granted = "Erteilt"
        override val missing = "Fehlt"
        override val enabledLabel = "Aktiviert"
        override val disabledLabel = "Deaktiviert"
        override val callAction = "Anrufen"
        override val hangupAction = "Auflegen"
        override val connectedPrefix = "Verbunden:"
        override val scanningEsp = "Suche ESP32-C3..."
        override val connectingPrefix = "Verbinde mit"
        override val disconnectedEsp = "Nicht mit ESP32-C3 verbunden"
        override val bleBridgeTitle = "BLE-Anrufbrücke → ESP32-C3"
        override val waitingShort = "Wartend"
        override val openWebUi = "Web-UI öffnen"
        override val permissionsNeededTitle = "Erforderliche Berechtigungen"
        override val permissionsNeededDesc = "Bitte erteilen Sie Berechtigungen für Anruferkennung, SMS-Weiterleitung und BLE-Übertragung:"
        override val permBle = "Bluetooth BLE (Suche & Verbindung)"
        override val permCallLog = "Anrufliste (eingehend, verpasst, ausgehend)"
        override val permPhoneState = "Telefonstatus (Anrufende erkennen)"
        override val permContacts = "Kontakte (Anrufername)"
        override val permCallPhone = "Anrufen vom Web-UI (CALL_PHONE)"
        override val permAnswerCalls = "Auflegen vom Web-UI (ANSWER_PHONE_CALLS)"
        override val permSms = "SMS-Weiterleitung (RECEIVE / READ / SEND SMS)"
        override val grantPermissions = "Berechtigungen erteilen"
        override val btOffWarning = "Bluetooth ist aus. Aktivieren Sie Bluetooth für ESP32-C3."
        override val turnOn = "Einschalten"
        override val stopScan = "Stopp"
        override val scanBle = "BLE scannen"
        override val syncNow = "Jetzt syncen"
        override val sendTestPacket = "Testpaket an ESP32 senden"
        override val foundBleDevices = "Gefundene BLE-Geräte"
        override val allNearbyBle = "Alle BLE-Geräte in der Nähe"
        override val preferKlicLinkBle = "Bevorzugt KlicLink / ESP32-C3 Geräte"
        override val allLabel = "Alle"
        override val searchingKlicLink = "Suche nach KlicLink-ESP32C3..."
        override val pressScanToFind = "Tippen Sie auf 'BLE scannen'"
        override val ensureEspOn = "Stellen Sie sicher, dass ESP32-C3 eingeschaltet ist."
        override val reconnectPrefix = "Erneut verbinden:"
        override val startScan = "Suche starten"
        override val callsInfoBanner = "Das Telefon sendet Anrufe per BLE an ESP32-C3. Aktive und erledigte Anrufe erscheinen auch im Web-UI."
        override val searchPlaceholder = "Nummer oder Name suchen..."
        override val filterAll = "Alle"
        override val filterMissed = "Verpasst"
        override val filterIncoming = "Eingehend"
        override val filterOutgoing = "Ausgehend"
        override val filterPending = "Ausstehend"
        override val sectionActiveCalls = "Aktuelle Anrufe (ausstehend)"
        override val sectionDoneCalls = "Erledigt (synchronisiert)"
        override val noCallPermissionTitle = "Keine Anruflisten-Berechtigung"
        override val noCallPermissionDesc = "Erteilen Sie Zugriff auf die Anrufliste für den automatischen ESP32-Abgleich."
        override val grantPermission = "Berechtigung erteilen"
        override val noCallsForFilter = "Keine Anrufe für diesen Filter."
        override val noCallsHint = "Eingehende oder ausgehende Anrufe werden hier angezeigt und an ESP32 gesendet."
        override val bleJsonTitle = "BLE JSON-Paket für ESP32"
        override val sendToEsp = "An ESP32 senden"
        override val sendCallDesc = "Anruf an ESP32 senden"
        override val tabCalls = "Anrufe"
        override val tabSms = "SMS"
        override val tabWifi = "ESP32 WLAN"
        override val tabSystem = "System"
        override val bleAndBgTitle = "BLE-Sync & Hintergrunddienst"
        override val autoSyncTitle = "Auto-Sync nach Anruf"
        override val autoSyncDesc = "Sendet Anrufdaten direkt nach Anrufende an ESP32-C3"
        override val autoReconnectTitle = "Auto-Wiederverbindung"
        override val autoReconnectDesc = "Verbindet BLE nach Trennung oder ESP32-Neustart neu"
        override val bgServiceTitle = "Dauerhafter Hintergrunddienst"
        override val bgServiceDesc = "Läuft nach Neustart, App-Wechsel und Sperrbildschirm weiter"
        override val directionsTitle = "Anrufarten für ESP32"
        override val directionsDesc = "Wählen Sie, welche Anrufe an ESP32-C3 übertragen werden."
        override val dirCheckIncoming = "Eingehende Anrufe"
        override val dirCheckMissed = "Verpasste Anrufe"
        override val dirCheckOutgoing = "Ausgehende Anrufe"
        override val viewLayoutTitle = "Datenansicht (Layout)"
        override val viewLayoutDesc = "Wählen Sie Hochformat (Aktuelle oben, Erledigt unten) oder 2 Spalten."
        override val layoutPortrait = "Hochformat (Aktuelle oben, Erledigt unten)"
        override val layoutLandscape = "Nebeneinander (2 Spalten)"
        override val layoutAuto = "Automatisch (nach Bildschirmbreite)"
        override val saveLayoutToEsp = "Ansicht speichern (Telefon + ESP32)"
        override val autoDoneTitle = "Automatisch erledigt nach Dauer"
        override val autoDoneDesc = "Anrufe über dem Schwellenwert (1 s – 5 Min) werden auf dem ESP32 automatisch als erledigt markiert."
        override val autoDoneSwitch = "Lange Anrufe automatisch abhaken"
        override val autoDoneThresholdPrefix = "Schwellenwert:"
        override val saveAutoDoneBtn = "Schwellenwert speichern (Telefon + ESP32)"
        override val webDialTitle = "Anrufen & Auflegen über Web-UI"
        override val webDialActiveDesc = "Aktiv: Mit derselben Taste können Sie einen Anruf starten und beenden."
        override val webDialMissingDesc = "Erteilen Sie CALL_PHONE und ANSWER_PHONE_CALLS."
        override val grantCallHangupBtn = "Anruf- & Auflege-Rechte erteilen"
        override val syncEspClockBtn = "ESP32-Uhr per BLE synchronisieren"
        override val languageCardTitle = "Sprache (Telefon & ESP32)"
        override val languageCardDesc = "Sprache für die Telefon-App und das ESP32-C3 Web-/OLED-Interface wählen (Standard: Englisch)."
        override val phoneLangLabel = "Telefon-App-Sprache"
        override val espLangLabel = "ESP32 Web- & OLED-Sprache"
        override val syncBothLangBtn = "Telefonsprache auch auf ESP32 anwenden"
        override val permSummaryTitle = "Telefon-Berechtigungen"
        override val permBgNotif = "Hintergrunddienst-Benachrichtigungen"
        override val checkPermissionsBtn = "Berechtigungen prüfen / erteilen"
        override val espStatusTitle = "ESP32-C3 Gerätestatus"
        override val bleConnectedPill = "BLE: Verbunden"
        override val bleDisconnectedPill = "BLE: Getrennt"
        override val wifiNone = "WLAN: Nicht verbunden"
        override val ipAddressLabel = "IP-Adresse"
        override val espClockTzLabel = "ESP32 Zeit & Zeitzone"
        override val uptimeSpiffsLabel = "Laufzeit / SPIFFS"
        override val awaitingCallLabel = "Wartend"
        override val doneLabel = "Erledigt"
        override val openIpBtn = "IP öffnen"
        override val openDnsBtn = "DNS öffnen"
        override val espStatusLoadingBle = "Lade Status von ESP32-C3..."
        override val espStatusDisconnected = "ESP32-C3 nicht verbunden. BLE verbinden oder IP eingeben."
        override val espWifiTitle = "ESP32-C3 WLAN-Einstellungen"
        override val viaBle = "Über BLE"
        override val viaHttp = "Über HTTP"
        override val scanEspWifiBtn = "WLAN auf ESP32 scannen"
        override val scanningEspWifi = "ESP32 scannt WLAN..."
        override val wifiSsidLabel = "WLAN-Name (SSID)"
        override val wifiPassLabel = "WLAN-Passwort"
        override val saveWifiRebootBtn = "WLAN speichern & ESP32 neu starten"
        override val espDeviceTitle = "Gerät, DNS, OLED & Zeitzone"
        override val espDeviceDesc = "Beim Speichern startet der ESP32-C3 mit den neuen Werten neu."
        override val bleDeviceNameLabel = "BLE-Gerätename"
        override val oledScreenLabel = "OLED-Display am C3:"
        override val oledOffLabel = "Deaktiviert"
        override val tzLabel = "Zeitzone (Sommer-/Winterzeit):"
        override val saveDeviceRebootBtn = "Speichern & ESP32 neu starten"
        override val rebootEspNowBtn = "ESP32-C3 jetzt neu starten"
        override val resetTimersTitle = "Boot-Reset-Timer (OLED Countdown)"
        override val resetTimersDesc = "Zeigt beim Start auf dem OLED die Warte- und Haltezeit zum Zurücksetzen an."
        override val resetStepPrompt = "1. Hinweis"
        override val resetStepHold = "2. Halten"
        override val resetStepRelease = "3. Loslassen"
        override val resetWaitTitle = "Wartezeit beim Start"
        override val resetWaitSubZero = "0 s = Start-Hinweis deaktiviert"
        override val resetWaitSub = "Sekunden bis Tastendruck (Standard 3 s)"
        override val resetHoldTitle = "Haltezeit-Countdown"
        override val resetHoldSub = "Haltedauer vor Zurücksetzen (Standard 5 s)"
        override val resetPinTitle = "Reset-Taste GPIO-Pin"
        override val resetPinSub = "Standard BOOT-Taste am ESP32-C3 ist GPIO 9"
        override val saveResetTimersBtn = "Timer speichern & ESP32 neu starten"
        override val factoryResetBtn = "ESP32 zurücksetzen & Speicher löschen"
        override val factoryResetTitle1 = "Bestätigung 1/2: Werkseinstellungen?"
        override val factoryResetBody1 = "WLAN-Daten, Einstellungen und CSV-Protokolle im ESP32-C3 werden gelöscht. Fortfahren?"
        override val factoryResetConfirm1 = "Weiter (1/2)"
        override val factoryResetTitle2 = "Letzte Warnung (2/2): Wirklich löschen?"
        override val factoryResetBody2 = "Alle gespeicherten Daten auf dem ESP32-C3 werden UNWIDERRUFLICH gelöscht."
        override val factoryResetConfirm2 = "JA, ALLES LÖSCHEN (2/2)"
        override val smsCardTitle = "SMS-Weiterleitung"
        override val smsCardDesc = "Leitet eingehende SMS automatisch an die Zielnummer weiter (mit ESP32-C3 synchronisiert)."
        override val smsPermWarning = "Erteilen Sie RECEIVE_SMS, READ_SMS und SEND_SMS für SMS-Weiterleitung."
        override val smsGrantPermBtn = "SMS-Rechte erteilen"
        override val smsEnableTitle = "SMS-Weiterleitung aktivieren"
        override val smsEnableDesc = "Eingehende SMS automatisch an Zielnummer senden"
        override val smsTargetLabel = "Zieltelefonnummer"
        override val smsIncludeSenderTitle = "Absender einfügen"
        override val smsIncludeSenderDesc = "Fügt Namen und Nummer des Absenders voran"
        override val smsFilterLabel = "Wort-/Nummernfilter (optional)"
        override val smsFilterPlaceholder = "z. B. Code, Rechnung, +49... (leer = alle)"
        override val smsUnsavedNote = "Ungespeicherte Änderungen — tippen Sie unten auf Speichern."
        override val smsSaveBtn = "SMS speichern (Telefon + ESP32)"
        override val smsTestBtn = "Test-SMS an Zielnummer senden"
        override val smsRecentLogsTitle = "Zuletzt weitergeleitete SMS:"
        override val openEspWebTitle = "ESP32-C3 Web-Oberfläche öffnen"
        override val openEspWebDesc = "IP-Adresse und mDNS-Name stehen auf dem OLED-Display."
        override val espAddrInputLabel = "ESP32-C3 IP- oder DNS-Adresse"
        override val openInBrowserBtn = "Im Browser öffnen"
        override val dnsReadBtn = "DNS / Lesen"
        override val firmwareCardTitle = "ESP32-C3 Firmware-Quellcode"
        override val showCodeBtn = "Code zeigen"
        override val hideCodeBtn = "Code verbergen"
        override val copyBtn = "Kopieren"
        override val saveFileBtn = "Datei speichern"
        override val shareBtn = "Teilen"
        override val fileSavedToast = "%s gespeichert!"
        override val fileCopiedToast = "%s kopiert"
        override val linesWord = "Zeilen"
        override val msgInvalidPhone = "Ungültige Telefonnummer."
        override val msgDialingPrefix = "Wähle:"
        override val msgDialNotificationPrefix = "Anruf in Benachrichtigung bereit:"
        override val msgDialGrantNeeded = "Nummer bereit (CALL_PHONE für Direktwahl erlauben):"
        override val msgHangupRequiresAndroid9 = "Auflegen erfordert Android 9 oder neuer."
        override val msgHangupPermMissing = "Bitte ANSWER_PHONE_CALLS in den Einstellungen erlauben."
        override val msgCallEnded = "Anruf beendet."
        override val msgNoActiveCall = "Kein aktiver Anruf zum Beenden."
        override val msgSmsNoSendPerm = "SEND_SMS Berechtigung fehlt."
        override val msgSmsNoTarget = "Keine Zielnummer für SMS festgelegt."
        override val msgSmsLoopBlocked = "Schleifenschutz: Absender entspricht Zielnummer."
        override val msgSmsForwardedTo = "SMS weitergeleitet an"
        override val msgSmsSendError = "SMS-Sendefehler:"
        override val hiddenNumber = "Unterdrückte Nummer"
        override val smsFromPrefix = "SMS von"
        override val testSmsBody = "Testnachricht aus der KlicLink-App."
        override val testSmsWebBody = "Testnachricht aus dem KlicLink ESP32-Webinterface."
        override val testSmsWebMissingNum = "Test-SMS vom Web nicht gesendet — Zielnummer fehlt."
        override val testSmsWebMissingShort = "Zielrufnummer für Test-SMS fehlt."
        override val notConfiguredShort = "(nicht festgelegt)"
        override val testCallerName = "Test-Anrufer"
        override val notifServiceStarting = "Verbindung & Anrufüberwachung aktiv"
        override val notifServiceConnected = "Verbunden mit %s (MTU %d)"
        override val notifServiceConnecting = "Verbinde mit %s..."
        override val notifServiceScanning = "Suche nach ESP32-C3..."
        override val notifServiceError = "BLE-Fehler: %s"
        override val notifServiceWaiting = "Warte auf BLE-Verbindung zum ESP32-C3"
        override val notifDialChannelName = "Web-UI-Anrufe"
        override val notifDialTitle = "Anruf vom ESP32 Web-UI"
        override val notifDialTapPrefix = "Zum Anrufen tippen:"
        override val bleNotSupported = "Dieses Gerät unterstützt kein Bluetooth Low Energy."
        override val bleDisabledError = "Aktivieren Sie Bluetooth auf Ihrem Telefon."
        override val bleMissingScanPerm = "Berechtigung zum Scannen von BLE-Geräten fehlt."
        override val bleScannerUnavailable = "BLE-Scanner nicht verfügbar."
        override val bleScanningDevices = "Suche nach ESP32-C3-Geräten..."
        override val bleScanFinished = "Suche beendet (%d Geräte)"
        override val bleScanFailed = "BLE-Suchfehler (Code %d)."
        override val bleAutoSearching = "Automatische Suche nach KlicLink ESP32-C3..."
        override val bleMissingConnectPerm = "BLUETOOTH_CONNECT-Berechtigung fehlt."
        override val bleInvalidMac = "Ungültige MAC-Adresse: %s"
        override val bleConnectedMtuReq = "Verbunden, fordere MTU 512 an..."
        override val bleEspRebootingLog = "ESP32 startet mit neuen Einstellungen neu..."
        override val bleDisconnectedStatus = "BLE-Verbindung getrennt (Status %d)"
        override val bleMtuDiscovering = "MTU=%d, suche Dienste..."
        override val bleGattDiscoveryError = "Fehler beim Erkennen der GATT-Dienste (%d)"
        override val bleNoServiceError = "Gerät hat keinen KlicLink GATT-Dienst."
        override val bleGattReady = "KlicLink GATT bereit (MTU %d)"
        override val bleOldFirmwareWarn = "Warnung: Ältere ESP32-Firmware ohne WiFi/Config BLE"
        override val bleCccdWarn = "Warnung: CCCD-Benachrichtigung nicht bestätigt"
        override val bleAckFallback = "Einstellungen auf ESP32 gespeichert."
        override val bleWebDialLog = "Anruf vom Web-UI: %s"
        override val bleWebHangupLog = "Auflegen vom Web-UI"
        override val bleWebTestSmsLog = "Test-SMS vom Web-UI angefordert"
        override val blePacketSentLog = "An ESP32 gesendet (%d B)"
        override val blePacketErrorLog = "Fehler beim Senden des BLE-Pakets"
        override val bleWifiTimeoutMsg = "WLAN-Scan ohne Antwort vom ESP32 abgelaufen. Prüfen Sie, ob esp32_c3_kliclink.ino aktuell ist."
        override val bleClockSyncedLog = "ESP32-C3-Uhr synchronisiert"
        override val bleUnknownDevice = "Unbekanntes BLE-Gerät"
        override val syncConnectEspFirst = "Verbinden Sie zuerst ESP32-C3 per BLE."
        override val syncAllSynced = "Alle Anrufe sind bereits mit ESP32 synchronisiert."
        override val syncSyncedCount = "%d Anrufe mit ESP32-C3 synchronisiert."
        override val syncTransferFailed = "Übertragung an ESP32-C3 fehlgeschlagen."
        override val syncEspNotConnected = "ESP32-C3 ist nicht verbunden."
        override val syncSingleCallSent = "Anruf (%s) an ESP32-C3 gesendet."
        override val syncSingleCallError = "Fehler beim Senden des Anrufs."
        override val syncSmsWebUpdatedOn = "SMS-Weiterleitung vom Web-UI aktualisiert (AKTIVIERT)."
        override val syncSmsWebUpdatedOff = "SMS-Weiterleitung vom Web-UI aktualisiert (DEAKTIVIERT)."
        override val bgServicePendingPerm = "Der Hintergrunddienst startet direkt nach Erteilen der Bluetooth-Berechtigung."
        override val autoDoneSavedBoth = "Auto-Erledigt (%s) auf Telefon und ESP32 gespeichert."
        override val autoDoneSavedEsp = "Auto-Erledigt auf ESP32 (%s) gespeichert."
        override val savedLocalEspUnreachable = "Lokal gespeichert (ESP32 nicht erreichbar)."
        override val wifiScanningBle = "ESP32-C3 scannt WLAN-Netzwerke per BLE..."
        override val wifiOldFirmwareMsg = "ESP32 hat ältere Firmware ohne BLE-WLAN-Dienst — esp32_c3_kliclink.ino aktualisieren."
        override val wifiNoneFound = "ESP32 fand keine WLAN-Netzwerke in der Nähe (%s)."
        override val wifiFoundCount = "%d WLAN-Netzwerke gefunden (%s)"
        override val wifiScanFailed = "WLAN-Scan fehlgeschlagen: zuerst ESP32-C3 per BLE verbinden (%s)"
        override val wifiEnterSsid = "WLAN-Namen (SSID) eingeben."
        override val wifiSentReboot = "WLAN '%s' an ESP32-C3 gesendet — Neustart..."
        override val wifiSaveFailed = "WLAN speichern fehlgeschlagen (%s): %s"
        override val wifiSavedFallback = "WLAN auf ESP32-C3 gespeichert."
        override val deviceSavedReboot = "Geräteeinstellungen (%s.local) gespeichert — ESP32 startet neu..."
        override val deviceSavedHttp = "Geräteeinstellungen auf ESP32 (%s) gespeichert."
        override val deviceSaveFailed = "Speichern fehlgeschlagen (%s): %s"
        override val espRebootingMsg = "ESP32-C3 startet neu..."
        override val espConnectBleReboot = "Verbinden Sie ESP32 per BLE für einen Neustart (%s)."
        override val statusRefreshed = "Status aktualisiert (%s)."
        override val resetTimersSavedReboot = "Timer (%ds/%ds, GPIO%d) gespeichert — ESP32 startet neu..."
        override val resetTimersSavedHttp = "Reset-Timer auf ESP32 (%s) gespeichert."
        override val savedLocalNeedLink = "Lokal gespeichert; BLE oder WLAN (%s) für Übertragung verbinden."
        override val smsEnterTarget = "Zieltelefonnummer für SMS-Weiterleitung eingeben."
        override val smsSavedReboot = "SMS-Weiterleitung gespeichert — ESP32 startet neu..."
        override val smsSavedHttp = "SMS-Weiterleitung auf Telefon und ESP32 (%s) gespeichert."
        override val smsSavedLocalOnly = "SMS lokal gespeichert (BLE oder WLAN für Sync verbinden)."
        override val settingsReadSuccess = "Einstellungen & Status von ESP32 (%s) gelesen"
        override val settingsReadFailed = "Lesen von %s fehlgeschlagen: %s"
        override val factoryResetSent = "Befehl zum Zurücksetzen und Löschen an ESP32 gesendet."
        override val factoryResetRunning = "ESP32-C3 setzt Einstellungen zurück und löscht Speicher..."
        override val factoryResetFailed = "Zurücksetzen fehlgeschlagen: %s"
        override val firmwareLoadError = "// Fehler beim Laden von %s"
        override val noResponseShort = "keine Antwort"
        override val noConnectionShort = "keine Verbindung"
        override val checkConnShort = "Verbindung prüfen"
        override val callRinging = "Klingelt"
        override val keepAwakeTitle = "App wach halten (Kein Ruhemodus)"
        override val keepAwakeSubtitle = "Hält einen Partial-Wake-Lock im Hintergrund für sofortige BLE- & Klingelalarme"
        override val batteryOptTitle = "Akku-Optimierung"
        override val batteryOptIgnored = "Uneingeschränkt — Android versetzt KlicLink nicht in den Ruhemodus"
        override val batteryOptNotIgnored = "Eingeschränkt — Android könnte Hintergrund-BLE drosseln"
        override val btnIgnoreBatteryOpt = "Akku-Optimierung ignorieren"
        override val espNoSleepLabel = "ESP32 Immer-Wach (Kein WLAN-Schlaf)"
        override val espNoSleepDesc = "Deaktiviert ESP32 Modem-Sleep für sofortige BLE-, HTTP- & USB-Antworten"
        override val espLedPinLabel = "Status-LED GPIO-Pin (-1 = aus)"
        override val espLedPinHint = "Blaue LED am ESP32-C3 SuperMini liegt auf GPIO 8"
        override val espLedActiveLowLabel = "Active-LOW LED-Logik"
        override val espLedHeartbeatLabel = "Heartbeat-Blinkintervall (gesund)"
        override val saveHardwareSettings = "LED & Energie speichern"
        override val hardwareSavedMsg = "ESP32 LED- & Energieeinstellungen gespeichert (%s)."
        override val hardwareSaveFailedMsg = "Hardware-Speicherung auf %s fehlgeschlagen: %s"
        override val usbSerialStatus = "USB Web Serial"
        override val usbConnected = "USB: Verbunden"
        override val usbDisconnected = "USB: Getrennt"
        override val sendUsbHtmlEmail = "USB-Oberfläche per E-Mail senden (HTML)"
        override val sendUsbHtmlEmailTitle = "Kabelgebundene USB PC-Oberfläche (Ohne WLAN)"
        override val sendUsbHtmlEmailDesc = "Exportiert offline kliclink_usb.html zum Öffnen in Chrome/Edge am PC per USB-Kabel."
        override val usbHtmlEmailSubject = "KlicLink USB Web Serial Oberfläche (kliclink_usb.html)"
        override val usbHtmlEmailBody = "Öffnen Sie die angehängte Datei kliclink_usb.html am PC in Chrome oder Edge und verbinden Sie den ESP32-C3 per USB."
        override val usbHtmlExportError = "USB-HTML-Export fehlgeschlagen: %s"
    }

    val Croatian: AppStrings = object : AppStrings {
        override val language = AppLanguage.HR
        override val navConnection = "Veza"
        override val navCalls = "Pozivi"
        override val navEsp32 = "ESP32 & Web"
        override val navSettings = "Postavke"
        override val dirIncoming = "Dolazni"
        override val dirMissed = "Propušteni"
        override val dirOutgoing = "Odlazni"
        override val syncPending = "Čeka slanje"
        override val syncSending = "Slanje..."
        override val syncSynced = "Poslano na ESP32"
        override val syncFailed = "Greška slanja"
        override val unknownCaller = "Nepoznat"
        override val save = "Spremi"
        override val cancel = "Odustani"
        override val close = "Zatvori"
        override val refresh = "Osvježi"
        override val connect = "Poveži"
        override val disconnect = "Prekini"
        override val granted = "Odobreno"
        override val missing = "Nedostaje"
        override val enabledLabel = "Uključeno"
        override val disabledLabel = "Isključeno"
        override val callAction = "Nazovi"
        override val hangupAction = "Prekini"
        override val connectedPrefix = "Povezano:"
        override val scanningEsp = "Tražim ESP32-C3..."
        override val connectingPrefix = "Povezivanje s"
        override val disconnectedEsp = "Nije povezano s ESP32-C3"
        override val bleBridgeTitle = "BLE most za pozive → ESP32-C3"
        override val waitingShort = "Čeka"
        override val openWebUi = "Otvori Web sučelje"
        override val permissionsNeededTitle = "Potrebne dozvole"
        override val permissionsNeededDesc = "Odobrite dozvole za evidenciju poziva, ime pozivatelja, SMS prosljeđivanje i BLE vezu:"
        override val permBle = "Bluetooth BLE (pretraga i veza)"
        override val permCallLog = "Dnevnik poziva (dolazni, propušteni, odlazni)"
        override val permPhoneState = "Stanje telefona (detekcija kraja poziva)"
        override val permContacts = "Imenik (ime pozivatelja)"
        override val permCallPhone = "Pozivanje s Web sučelja (CALL_PHONE)"
        override val permAnswerCalls = "Prekid poziva s Web sučelja (ANSWER_PHONE_CALLS)"
        override val permSms = "Prosljeđivanje SMS poruka (RECEIVE/READ/SEND_SMS)"
        override val grantPermissions = "Odobri dozvole"
        override val btOffWarning = "Bluetooth je isključen. Uključite ga za ESP32-C3."
        override val turnOn = "Uključi"
        override val stopScan = "Zaustavi"
        override val scanBle = "Skeniraj BLE"
        override val syncNow = "Sinkroniziraj"
        override val sendTestPacket = "Pošalji testni paket na ESP32"
        override val foundBleDevices = "Pronađeni BLE uređaji"
        override val allNearbyBle = "Svi BLE uređaji u blizini"
        override val preferKlicLinkBle = "Prioritet KlicLink / ESP32-C3 uređajima"
        override val allLabel = "Svi"
        override val searchingKlicLink = "Traženje KlicLink-ESP32C3 uređaja..."
        override val pressScanToFind = "Dodirnite 'Skeniraj BLE' za pronalazak ESP32-C3"
        override val ensureEspOn = "Provjerite je li ESP32-C3 uključen."
        override val reconnectPrefix = "Ponovo poveži:"
        override val startScan = "Pokreni pretragu"
        override val callsInfoBanner = "Telefon šalje pozive na ESP32-C3 putem BLE-a. Aktualni i obavljeni pozivi prikazuju se uživo i na Web sučelju."
        override val searchPlaceholder = "Traži broj ili ime..."
        override val filterAll = "Svi"
        override val filterMissed = "Propušteni"
        override val filterIncoming = "Dolazni"
        override val filterOutgoing = "Odlazni"
        override val filterPending = "Na čekanju"
        override val sectionActiveCalls = "Aktualni pozivi (na čekanju)"
        override val sectionDoneCalls = "Obavljeno (poslano)"
        override val noCallPermissionTitle = "Nedostaje dozvola za pozive"
        override val noCallPermissionDesc = "Odobrite pristup dnevniku poziva za automatsko slanje na ESP32-C3."
        override val grantPermission = "Odobri dozvolu"
        override val noCallsForFilter = "Nema poziva za odabrani filter."
        override val noCallsHint = "Dolazni, propušteni i odlazni pozivi pojavit će se ovdje i automatski poslati na ESP32."
        override val bleJsonTitle = "BLE JSON paket za ESP32"
        override val sendToEsp = "Pošalji na ESP32"
        override val sendCallDesc = "Pošalji poziv na ESP32"
        override val tabCalls = "Pozivi"
        override val tabSms = "SMS"
        override val tabWifi = "ESP32 WiFi"
        override val tabSystem = "Sustav"
        override val bleAndBgTitle = "BLE prijenos i rad u pozadini"
        override val autoSyncTitle = "Automatsko slanje nakon poziva"
        override val autoSyncDesc = "Odmah nakon završetka poziva šalje podatke na ESP32-C3"
        override val autoReconnectTitle = "Automatsko ponovno povezivanje"
        override val autoReconnectDesc = "Automatski spaja BLE nakon prekida ili restarta ESP32"
        override val bgServiceTitle = "Stalna usluga u pozadini"
        override val bgServiceDesc = "Radi nakon pokretanja telefona, promjene aplikacije i zaključanog zaslona"
        override val directionsTitle = "Vrste poziva za ESP32"
        override val directionsDesc = "Odaberite koje pozive aplikacija šalje na ESP32-C3."
        override val dirCheckIncoming = "Dolazni pozivi"
        override val dirCheckMissed = "Propušteni pozivi"
        override val dirCheckOutgoing = "Odlazni pozivi"
        override val viewLayoutTitle = "Prikaz podataka (Okomiti / Usporedni)"
        override val viewLayoutDesc = "Okomiti prikaz stavlja aktualne pozive gore, a obavljene dolje."
        override val layoutPortrait = "Okomiti (Aktualni gore, Obavljeno dolje)"
        override val layoutLandscape = "Usporedni (2 stupca)"
        override val layoutAuto = "Automatski (po širini zaslona)"
        override val saveLayoutToEsp = "Spremi prikaz (Telefon + ESP32)"
        override val autoDoneTitle = "Automatski obavljeno po trajanju"
        override val autoDoneDesc = "Svaki poziv dulji od praga (1 s – 5 min) automatski se označava kao obavljen na ESP32."
        override val autoDoneSwitch = "Automatski označi duge pozive"
        override val autoDoneThresholdPrefix = "Prag trajanja:"
        override val saveAutoDoneBtn = "Spremi prag (Telefon + ESP32)"
        override val webDialTitle = "Pozivanje i prekid jednim gumbom"
        override val webDialActiveDesc = "Aktivno: Istim gumbom možete započeti poziv i prekinuti ga."
        override val webDialMissingDesc = "Odobrite CALL_PHONE i ANSWER_PHONE_CALLS dozvole."
        override val grantCallHangupBtn = "Odobri dozvole za poziv i prekid"
        override val syncEspClockBtn = "Sinkroniziraj sat ESP32 putem BLE"
        override val languageCardTitle = "Jezik (Telefon i ESP32)"
        override val languageCardDesc = "Odaberite jezik aplikacije na telefonu te Web/OLED sučelja na ESP32-C3 (zadano: engleski)."
        override val phoneLangLabel = "Jezik aplikacije na telefonu"
        override val espLangLabel = "Jezik na ESP32 (Web & OLED)"
        override val syncBothLangBtn = "Primijeni jezik telefona i na ESP32"
        override val permSummaryTitle = "Pregled dozvola telefona"
        override val permBgNotif = "Obavijesti usluge u pozadini"
        override val checkPermissionsBtn = "Provjeri / odobri dozvole"
        override val espStatusTitle = "Status ESP32-C3 uređaja"
        override val bleConnectedPill = "BLE: Povezano"
        override val bleDisconnectedPill = "BLE: Prekinuto"
        override val wifiNone = "WiFi: Nije povezano"
        override val ipAddressLabel = "IP adresa"
        override val espClockTzLabel = "Sat ESP32 i zona"
        override val uptimeSpiffsLabel = "Radi / SPIFFS"
        override val awaitingCallLabel = "Čeka"
        override val doneLabel = "Obavljeno"
        override val openIpBtn = "Otvori IP"
        override val openDnsBtn = "Otvori DNS"
        override val espStatusLoadingBle = "Dohvaćam status s ESP32-C3..."
        override val espStatusDisconnected = "ESP32-C3 nije povezan. Povežite BLE ili unesite IP."
        override val espWifiTitle = "WiFi postavke na ESP32-C3"
        override val viaBle = "Putem BLE"
        override val viaHttp = "Putem HTTP"
        override val scanEspWifiBtn = "Skeniraj WiFi mreže na ESP32"
        override val scanningEspWifi = "ESP32 skenira WiFi mreže..."
        override val wifiSsidLabel = "Naziv WiFi mreže (SSID)"
        override val wifiPassLabel = "WiFi lozinka"
        override val saveWifiRebootBtn = "Spremi WiFi i restartaj ESP32"
        override val espDeviceTitle = "Uređaj, DNS, OLED i vremenska zona"
        override val espDeviceDesc = "Spremanjem se postavke zapisuju i ESP32-C3 se automatski ponovno pokreće."
        override val bleDeviceNameLabel = "BLE naziv uređaja"
        override val oledScreenLabel = "OLED zaslon na C3:"
        override val oledOffLabel = "Isključen"
        override val tzLabel = "Vremenska zona:"
        override val saveDeviceRebootBtn = "Spremi i restartaj ESP32"
        override val rebootEspNowBtn = "Ponovno pokreni ESP32-C3 sada"
        override val resetTimersTitle = "Reset pri pokretanju ESP32 (OLED odbrojavanje)"
        override val resetTimersDesc = "Pri pokretanju OLED javlja kada pritisnuti gumb, odbrojava sekunde držanja i briše memoriju pri puštanju."
        override val resetStepPrompt = "1. Poziv"
        override val resetStepHold = "2. Drži"
        override val resetStepRelease = "3. Pusti"
        override val resetWaitTitle = "Čekanje na pritisak pri pokretanju"
        override val resetWaitSubZero = "0 s = poziv pri pokretanju onemogućen"
        override val resetWaitSub = "Sekunde čekanja na pritisak (zadano 3 s)"
        override val resetHoldTitle = "Odbrojavanje držanja gumba"
        override val resetHoldSub = "Sekunde držanja do brisanja (zadano 5 s)"
        override val resetPinTitle = "GPIO pin gumba za reset"
        override val resetPinSub = "Standardni BOOT gumb na ESP32-C3 je GPIO 9"
        override val saveResetTimersBtn = "Spremi tajmere i pokreni ESP32"
        override val factoryResetBtn = "Tvornički reset ESP32 i brisanje memorije"
        override val factoryResetTitle1 = "Potvrda 1/2: Tvorničko resetiranje?"
        override val factoryResetBody1 = "Ovo će izbrisati spremljenu WiFi lozinku, postavke i CSV zapise na ESP32-C3. Nastaviti?"
        override val factoryResetConfirm1 = "Nastavi (1/2)"
        override val factoryResetTitle2 = "Zadnje upozorenje (2/2): Jeste li sigurni?"
        override val factoryResetBody2 = "Svi podaci na ESP32-C3 bit će TRAJNO izbrisani, a uređaj će se ponovno pokrenuti."
        override val factoryResetConfirm2 = "DA, IZBRIŠI SVE (2/2)"
        override val smsCardTitle = "Prosljeđivanje SMS poruka"
        override val smsCardDesc = "Primljene SMS poruke automatski prosljeđuje na odabrani broj (sinkronizirano s ESP32-C3)."
        override val smsPermWarning = "Odobrite RECEIVE_SMS, READ_SMS i SEND_SMS dozvole za prosljeđivanje SMS-a."
        override val smsGrantPermBtn = "Odobri SMS dozvole"
        override val smsEnableTitle = "Uključi prosljeđivanje SMS-a"
        override val smsEnableDesc = "Automatski proslijedi dolazni SMS na ciljni broj"
        override val smsTargetLabel = "Ciljni telefonski broj"
        override val smsIncludeSenderTitle = "Uključi pošiljatelja u SMS"
        override val smsIncludeSenderDesc = "Dodaje ime i broj izvornog pošiljatelja na početak"
        override val smsFilterLabel = "Filter riječi ili brojeva (opcionalno)"
        override val smsFilterPlaceholder = "npr. kod, račun, +3859... (prazno = svi SMS)"
        override val smsUnsavedNote = "Nespremljene promjene — dodirnite Spremi dolje kako bi vrijedile za dolazne SMS-ove."
        override val smsSaveBtn = "Spremi SMS postavke (Telefon + ESP32)"
        override val smsTestBtn = "Pošalji testni SMS na ciljni broj"
        override val smsRecentLogsTitle = "Zadnje proslijeđene SMS poruke:"
        override val openEspWebTitle = "Otvori ESP32-C3 Web sučelje"
        override val openEspWebDesc = "Na OLED zaslonu prikazuju se IP adresa i DNS ime."
        override val espAddrInputLabel = "IP ili DNS adresa ESP32-C3"
        override val openInBrowserBtn = "Otvori u pregledniku"
        override val dnsReadBtn = "DNS / Učitaj"
        override val firmwareCardTitle = "Izvorni kod ESP32-C3"
        override val showCodeBtn = "Prikaži kod"
        override val hideCodeBtn = "Sakrij kod"
        override val copyBtn = "Kopiraj"
        override val saveFileBtn = "Spremi datoteku"
        override val shareBtn = "Podijeli"
        override val fileSavedToast = "%s spremljeno!"
        override val fileCopiedToast = "%s kopirano"
        override val linesWord = "linija"
        override val msgInvalidPhone = "Neispravan telefonski broj."
        override val msgDialingPrefix = "Pozivam:"
        override val msgDialNotificationPrefix = "Poziv pripremljen u obavijesti:"
        override val msgDialGrantNeeded = "Broj spreman (odobrite CALL_PHONE za izravni poziv):"
        override val msgHangupRequiresAndroid9 = "Prekid poziva zahtijeva Android 9 ili noviji."
        override val msgHangupPermMissing = "Odobrite ANSWER_PHONE_CALLS u postavkama za prekid poziva."
        override val msgCallEnded = "Poziv prekinut."
        override val msgNoActiveCall = "Trenutno nema aktivnog poziva."
        override val msgSmsNoSendPerm = "Nedostaje SEND_SMS dozvola."
        override val msgSmsNoTarget = "Ciljni broj za SMS nije postavljen."
        override val msgSmsLoopBlocked = "Zaštita od petlje: pošiljatelj je jednak ciljnom broju."
        override val msgSmsForwardedTo = "SMS proslijeđen na"
        override val msgSmsSendError = "Greška slanja SMS-a:"
        override val hiddenNumber = "Skriveni broj"
        override val smsFromPrefix = "SMS od"
        override val testSmsBody = "Testna poruka iz aplikacije KlicLink."
        override val testSmsWebBody = "Testna poruka iz ESP32 Web sučelja KlicLink."
        override val testSmsWebMissingNum = "Testni SMS s weba nije poslan — nedostaje ciljni broj."
        override val testSmsWebMissingShort = "Nedostaje ciljni telefonski broj za testni SMS."
        override val notConfiguredShort = "(nije postavljeno)"
        override val testCallerName = "Testni Pozivatelj"
        override val notifServiceStarting = "Povezivanje i nadzor poziva aktivni"
        override val notifServiceConnected = "Povezano s %s (MTU %d)"
        override val notifServiceConnecting = "Povezivanje s %s..."
        override val notifServiceScanning = "Tražim ESP32-C3..."
        override val notifServiceError = "BLE greška: %s"
        override val notifServiceWaiting = "Čekam BLE vezu s ESP32-C3"
        override val notifDialChannelName = "Poziv s Web sučelja"
        override val notifDialTitle = "Poziv s ESP32 Web sučelja"
        override val notifDialTapPrefix = "Dodirnite za poziv:"
        override val bleNotSupported = "Uređaj ne podržava Bluetooth Low Energy."
        override val bleDisabledError = "Uključite Bluetooth na telefonu."
        override val bleMissingScanPerm = "Nedostaje dozvola za pretragu BLE uređaja."
        override val bleScannerUnavailable = "BLE skener nije dostupan."
        override val bleScanningDevices = "Traženje ESP32-C3 uređaja..."
        override val bleScanFinished = "Pretraga završena (%d uređaja)"
        override val bleScanFailed = "Greška BLE pretrage (kod %d)."
        override val bleAutoSearching = "Automatsko traženje KlicLink ESP32-C3..."
        override val bleMissingConnectPerm = "Nedostaje BLUETOOTH_CONNECT dozvola."
        override val bleInvalidMac = "Neispravna MAC adresa: %s"
        override val bleConnectedMtuReq = "Povezano, tražim MTU 512..."
        override val bleEspRebootingLog = "ESP32 se ponovo pokreće s novim postavkama..."
        override val bleDisconnectedStatus = "BLE veza prekinuta (status %d)"
        override val bleMtuDiscovering = "MTU=%d, otkrivam servise..."
        override val bleGattDiscoveryError = "Greška pri otkrivanju GATT servisa (%d)"
        override val bleNoServiceError = "Uređaj nema KlicLink GATT servis."
        override val bleGattReady = "KlicLink GATT spreman (MTU %d)"
        override val bleOldFirmwareWarn = "Upozorenje: stari kod na ESP32 bez WiFi/Config BLE"
        override val bleCccdWarn = "Upozorenje: CCCD pretplata za postavke nije potvrđena"
        override val bleAckFallback = "Postavke spremljene na ESP32."
        override val bleWebDialLog = "Poziv s weba: %s"
        override val bleWebHangupLog = "Prekid poziva s weba"
        override val bleWebTestSmsLog = "Zahtjev za testni SMS s weba"
        override val blePacketSentLog = "Poslano na ESP32 (%d B)"
        override val blePacketErrorLog = "Greška slanja BLE paketa"
        override val bleWifiTimeoutMsg = "WiFi skeniranje isteklo bez odgovora ESP32. Provjerite je li na ESP32-C3 učitan novi esp32_c3_kliclink.ino."
        override val bleClockSyncedLog = "Sat ESP32-C3 sinkroniziran"
        override val bleUnknownDevice = "Nepoznati BLE uređaj"
        override val syncConnectEspFirst = "Prvo povežite ESP32-C3 putem BLE-a."
        override val syncAllSynced = "Svi pozivi su već sinkronizirani s ESP32."
        override val syncSyncedCount = "Sinkronizirano %d poziva na ESP32-C3."
        override val syncTransferFailed = "Prijenos na ESP32-C3 nije uspio."
        override val syncEspNotConnected = "ESP32-C3 nije povezan."
        override val syncSingleCallSent = "Poziv (%s) poslan na ESP32-C3."
        override val syncSingleCallError = "Greška pri slanju poziva."
        override val syncSmsWebUpdatedOn = "SMS prosljeđivanje ažurirano s weba (UKLJUČENO)."
        override val syncSmsWebUpdatedOff = "SMS prosljeđivanje ažurirano s weba (ISKLJUČENO)."
        override val bgServicePendingPerm = "Stalna usluga pokrenut će se odmah nakon odobrenja Bluetooth dozvole."
        override val autoDoneSavedBoth = "Auto-završeno (%s) spremljeno na telefon i ESP32."
        override val autoDoneSavedEsp = "Auto-završeno spremljeno na ESP32 (%s)."
        override val savedLocalEspUnreachable = "Spremljeno lokalno na telefonu (ESP32 nedostupan)."
        override val wifiScanningBle = "ESP32-C3 skenira obližnje WiFi mreže putem BLE-a..."
        override val wifiOldFirmwareMsg = "ESP32 ima stariji firmware bez BLE WiFi servisa — ažurirajte esp32_c3_kliclink.ino."
        override val wifiNoneFound = "ESP32 nije pronašao obližnje WiFi mreže (%s)."
        override val wifiFoundCount = "Pronađeno %d WiFi mreža (%s)"
        override val wifiScanFailed = "WiFi skeniranje nije uspjelo: prvo povežite ESP32-C3 putem BLE-a (%s)"
        override val wifiEnterSsid = "Unesite naziv WiFi mreže (SSID)."
        override val wifiSentReboot = "WiFi '%s' poslan na ESP32-C3 — ponovno pokretanje..."
        override val wifiSaveFailed = "Spremanje WiFi-a nije uspjelo (%s): %s"
        override val wifiSavedFallback = "WiFi spremljen na ESP32-C3."
        override val deviceSavedReboot = "Postavke uređaja (%s.local) spremljene — ponovno pokretanje ESP32..."
        override val deviceSavedHttp = "Postavke uređaja spremljene na ESP32 (%s)."
        override val deviceSaveFailed = "Spremanje uređaja nije uspjelo (%s): %s"
        override val espRebootingMsg = "ESP32-C3 se ponovo pokreće..."
        override val espConnectBleReboot = "Povežite ESP32 putem BLE-a za ponovno pokretanje s telefona (%s)."
        override val statusRefreshed = "Status osvježen (%s)."
        override val resetTimersSavedReboot = "Tajmeri (%ds/%ds, GPIO%d) spremljeni — ponovno pokretanje ESP32..."
        override val resetTimersSavedHttp = "Tajmeri resetiranja spremljeni na ESP32 (%s)."
        override val savedLocalNeedLink = "Spremljeno lokalno na telefonu; povežite BLE ili WiFi (%s) za slanje na ESP32."
        override val smsEnterTarget = "Unesite ciljni telefonski broj za prosljeđivanje SMS-a."
        override val smsSavedReboot = "SMS prosljeđivanje spremljeno — ponovno pokretanje ESP32..."
        override val smsSavedHttp = "SMS prosljeđivanje spremljeno na telefon i ESP32 (%s)."
        override val smsSavedLocalOnly = "SMS postavke spremljene na telefonu (povežite BLE ili WiFi za ESP32)."
        override val settingsReadSuccess = "Postavke i status pročitani s ESP32 (%s)"
        override val settingsReadFailed = "Čitanje s %s nije uspjelo: %s"
        override val factoryResetSent = "Naredba za tvornički reset i čišćenje memorije poslana na ESP32."
        override val factoryResetRunning = "ESP32-C3 resetira postavke i čisti memoriju..."
        override val factoryResetFailed = "Tvornički reset nije uspio: %s"
        override val firmwareLoadError = "// Greška pri učitavanju %s"
        override val noResponseShort = "nema odgovora"
        override val noConnectionShort = "nema veze"
        override val checkConnShort = "provjerite vezu"
        override val callRinging = "Zvoni"
        override val keepAwakeTitle = "Drži aplikaciju budnom (Bez spavanja)"
        override val keepAwakeSubtitle = "Održava djelomični WakeLock u pozadini kako BLE i zvonjenje ne bi kasnili"
        override val batteryOptTitle = "Optimizacija baterije"
        override val batteryOptIgnored = "Neograničeno — Android neće uspavati KlicLink u pozadini"
        override val batteryOptNotIgnored = "Ograničeno — Android može usporiti BLE vezu u pozadini"
        override val btnIgnoreBatteryOpt = "Isključi optimizaciju baterije"
        override val espNoSleepLabel = "ESP32 uvijek budan (Bez Wi-Fi spavanja)"
        override val espNoSleepDesc = "Onemogućuje štednju modema na ESP32 za trenutan odziv BLE, HTTP i USB veze"
        override val espLedPinLabel = "GPIO pin LED diode (-1 = isključeno)"
        override val espLedPinHint = "Plava LED na ESP32-C3 SuperMini je na GPIO 8"
        override val espLedActiveLowLabel = "Active-LOW LED logika"
        override val espLedHeartbeatLabel = "Puls LED diode kod ispravne veze"
        override val saveHardwareSettings = "Spremi LED i napajanje"
        override val hardwareSavedMsg = "Postavke LED-a i napajanja spremljene na ESP32 (%s)."
        override val hardwareSaveFailedMsg = "Spremanje hardvera na %s nije uspjelo: %s"
        override val usbSerialStatus = "USB serijska veza"
        override val usbConnected = "USB: Povezano"
        override val usbDisconnected = "USB: Nije povezano"
        override val sendUsbHtmlEmail = "Pošalji USB sučelje e-poštom (HTML)"
        override val sendUsbHtmlEmailTitle = "Žičano USB sučelje za PC (Bez Wi-Fi mreže)"
        override val sendUsbHtmlEmailDesc = "Izvozi offline kliclink_usb.html datoteku za otvaranje u Chrome/Edge pregledniku preko USB kabela."
        override val usbHtmlEmailSubject = "KlicLink USB Web Serial sučelje (kliclink_usb.html)"
        override val usbHtmlEmailBody = "Spremite priloženu kliclink_usb.html datoteku na PC i otvorite je u Chromeu ili Edgeu uz ESP32-C3 spojen na USB."
        override val usbHtmlExportError = "Izvoz USB HTML priloga nije uspio: %s"
    }

    fun forCode(code: String?): AppStrings = when (AppLanguage.fromCode(code)) {
        AppLanguage.EN -> English
        AppLanguage.SL -> Slovenian
        AppLanguage.DE -> German
        AppLanguage.HR -> Croatian
    }
}

val LocalStrings = staticCompositionLocalOf { AppStringsCatalog.English }
