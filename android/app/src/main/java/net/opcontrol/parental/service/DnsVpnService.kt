// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.telecom.TelecomManager
import android.util.Log
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.core.AdBlockPolicy
import net.opcontrol.parental.core.BackgroundDomains
import net.opcontrol.parental.core.DnsPacket
import net.opcontrol.parental.core.DomainUtil
import net.opcontrol.parental.core.LockOverlayPolicy
import net.opcontrol.parental.core.TunPacketCodec
import net.opcontrol.parental.core.TunReadLoop
import net.opcontrol.parental.core.TunReadSource
import net.opcontrol.parental.core.WebsiteFilterRules
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.TamperEventDto
import net.opcontrol.parental.sync.AdBlockTracker
import net.opcontrol.parental.sync.CategoryCache
import net.opcontrol.parental.sync.DnsEventRecorder
import net.opcontrol.parental.ui.AppLanguage
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class DnsVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private var input: FileInputStream? = null
    private var output: FileOutputStream? = null
    private var executor: ExecutorService? = null
    private var readerThread: Thread? = null
    private var upstreamThread: Thread? = null
    private var forwarder: DnsForwarder? = null
    private val outputLock = Any()
    private val restartHandler = Handler(Looper.getMainLooper())
    private val lastNotified = ConcurrentHashMap<String, Long>()
    private val lastAdCounted = ConcurrentHashMap<String, Long>()
    @Volatile private var lastAnyNotification = 0L
    @Volatile private var upstreams: List<InetAddress> = listOf(InetAddress.getByName("1.1.1.1"))
    @Volatile private var stopping = false

    override fun onCreate() {
        super.onCreate()
        AppRepository.init(applicationContext)
        createChannels()
        instance = this
        guardHandler.post(guardTick)
    }

    private val guardHandler = Handler(Looper.getMainLooper())
    private val guardTick = object : Runnable {
        override fun run() {
            try {
                ConnectionGuard.tick(applicationContext)
            } catch (_: Exception) {
            }
            guardHandler.postDelayed(this, net.opcontrol.parental.core.ConnectionGuardRules.CHECK_MS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppRepository.init(applicationContext)
        startForeground(VPN_NOTIFICATION_ID, buildNotification())
        if (!AppRepository.isEnrolled()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (isRunning) return START_STICKY
        if (!DevicePermissions.hasVpnConsent(applicationContext)) {
            Log.i(TAG, "VPN consent not granted yet; website filter stays off")
            stopVpn(reportRevoked = false)
            return START_NOT_STICKY
        }
        if (!startVpn()) {
            stopVpn(reportRevoked = false)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onRevoke() {
        Log.w(TAG, "VPN was revoked by the user or another VPN")
        stopVpn(reportRevoked = true)
        super.onRevoke()
    }

    override fun onDestroy() {
        guardHandler.removeCallbacks(guardTick)
        stopVpn(reportRevoked = false)
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun startVpn(): Boolean {
        return try {
            val builder = Builder()
                .setSession(getString(R.string.app_name))
                .setMtu(TUN_MTU)
                .addAddress(VIRTUAL_IPV4, 32)
                .addDnsServer(VIRTUAL_DNS_IPV4)
                .addRoute(VIRTUAL_DNS_IPV4, 32)
                .addAddress(VIRTUAL_IPV6, 128)
                .addDnsServer(VIRTUAL_DNS_IPV6)
                .addRoute(VIRTUAL_DNS_IPV6, 128)
            try {
                builder.addDisallowedApplication(packageName)
            } catch (ex: Exception) {
                Log.w(TAG, "Could not exclude our package from the VPN", ex)
            }
            excludeDialerPackages(builder)
            tvExcluded = tvAppsOutsideFilter()
            for (pkg in tvExcluded) {
                try {
                    builder.addDisallowedApplication(pkg)
                } catch (_: Exception) {
                    // Not installed on this TV.
                }
            }
            val descriptor = builder.establish() ?: run {
                Log.w(TAG, "VpnService.Builder.establish returned null")
                return false
            }
            tun = descriptor
            input = FileInputStream(descriptor.fileDescriptor)
            output = FileOutputStream(descriptor.fileDescriptor)
            refreshUpstreams()
            forwarder = DnsForwarder(this) { upstreams }
            executor = Executors.newFixedThreadPool(WORKER_THREADS)
            stopping = false
            isRunning = true
            AppRepository.setVpnActive(true)
            AppRepository.setVpnArmed(true)
            readerThread = Thread({ readLoop() }, "oc-dns-tun").also { it.start() }
            upstreamThread = Thread({
                while (isRunning && !stopping) {
                    try {
                        refreshUpstreams()
                        Thread.sleep(UPSTREAM_REFRESH_MS)
                    } catch (_: InterruptedException) {
                        break
                    } catch (_: Exception) {
                    }
                }
            }, "oc-dns-upstreams").also { it.start() }
            Log.i(TAG, "DNS-only VPN started with upstreams $upstreams")
            true
        } catch (ex: Exception) {
            Log.e(TAG, "Could not start DNS-only VPN", ex)
            false
        }
    }

    @Volatile private var tvExcluded: Set<String> = emptySet()

    private fun tvAppsOutsideFilter(): Set<String> {
        if (!net.opcontrol.parental.core.TvMode.isTv(applicationContext)) return emptySet()
        return try {
            val home = net.opcontrol.parental.tv.TvConfigStore(applicationContext).load().apps.map { it.packageName }
            val probe = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("http://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
            @Suppress("DEPRECATION")
            val browsers = packageManager.queryIntentActivities(probe, android.content.pm.PackageManager.MATCH_ALL)
                .mapNotNull { it.activityInfo?.packageName }.toSet()
            net.opcontrol.parental.core.TvFilterRules.outsideFilter(home, browsers)
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun excludeDialerPackages(builder: Builder) {
        val packages = LockOverlayPolicy.KNOWN_PHONE_PACKAGES.toMutableSet()
        try {
            val telecom = getSystemService(TelecomManager::class.java)
            telecom?.defaultDialerPackage?.takeIf { it.isNotBlank() }?.let { packages.add(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                telecom?.systemDialerPackage?.takeIf { it.isNotBlank() }?.let { packages.add(it) }
            }
        } catch (_: Exception) {
        }
        for (pkg in packages) {
            if (pkg == packageName) continue
            try {
                packageManager.getPackageInfo(pkg, 0)
                builder.addDisallowedApplication(pkg)
            } catch (_: Exception) {
            }
        }
    }

    private fun readLoop() {
        val source = object : TunReadSource {
            override fun awaitReadable(timeoutMs: Int): Boolean {
                val stream = input ?: throw IllegalStateException("VPN input closed")
                val pollFd = StructPollfd().also {
                    it.fd = stream.fd
                    it.events = OsConstants.POLLIN.toShort()
                }
                val ready = Os.poll(arrayOf(pollFd), timeoutMs)
                if (ready <= 0) return false
                val revents = pollFd.revents.toInt()
                return (revents and (
                    OsConstants.POLLIN or OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL
                    )) != 0
            }

            override fun read(buffer: ByteArray): Int {
                return input?.read(buffer) ?: -1
            }
        }
        TunReadLoop(
            source = source,
            isActive = { isRunning && !stopping },
            onPacket = { packet ->
                try {
                    executor?.execute { handlePacket(packet) }
                    true
                } catch (_: Exception) {
                    false
                }
            },
            onEnded = { reason ->
                if (!stopping && isRunning) {
                    Log.w(TAG, "VPN read ended: $reason; restarting the filter")
                    restartHandler.postDelayed({ restartTunnel() }, RESTART_DELAY_MS)
                }
            },
            pollTimeoutMs = TunReadLoop.POLL_TIMEOUT_MS
        ).run()
    }

    private fun handlePacket(packet: ByteArray) {
        try {
            val query = TunPacketCodec.parseDnsQuery(packet) ?: return
            val response = buildDnsResponse(query.payload) ?: return
            val udpPacket = TunPacketCodec.buildDnsResponse(query, response)
            synchronized(outputLock) {
                output?.write(udpPacket)
                output?.flush()
            }
        } catch (ex: Exception) {
            Log.d(TAG, "DNS packet handling failed: ${ex.message}")
        }
    }

    private fun buildDnsResponse(payload: ByteArray): ByteArray? {
        val parsed = DnsPacket.tryParseQuestion(payload)
        val name = parsed?.name.orEmpty()
        val now = Instant.now()
        if (parsed != null && WebsiteFilterRules.isCanary(name)) {
            return DnsPacket.buildNxdomainResponse(payload, parsed)
        }

        val state = AppRepository.deviceState.value
        val zone = ZoneId.systemDefault()
        val reason = WebsiteFilterRules.blockReason(
            state,
            name,
            zone,
            now,
            enabledCategoryKey = { domain ->
                CategoryCache.getEnabledCategory(domain, state?.categories.orEmpty())
            },
            serverHost = serverHost()
        )
        if (reason != null && parsed != null) {
            val normalized = name.trim().trimEnd('.').lowercase(Locale.ROOT)
            if (AdBlockPolicy.isSilent(reason)) {
                // Silent ad/tracker block: no notification, visit, block event or alert.
                // Only the daily count and the short in-memory parent log are updated.
                if (shouldCountAdBlock(normalized)) {
                    AdBlockTracker.record(normalized)
                }
                return DnsPacket.buildBlockedResponse(payload, parsed)
            }
            val registrable = DomainUtil.getRegistrableDomain(name)
            if (registrable != null) {
                DnsEventRecorder.recordVisit(name, registrable, true, reason)
            }
            DnsEventRecorder.recordBlockEvent("site", registrable ?: normalized, normalized)
            notifyBlocked(normalized)
            return DnsPacket.buildBlockedResponse(payload, parsed)
        }

        if (parsed != null) {
            val registrable = DomainUtil.getRegistrableDomain(name)
            if (registrable != null && DnsPacket.isAddressType(parsed.type)) {
                DnsEventRecorder.recordVisit(name, registrable, false)
            }
        }

        val forwarded = forwarder?.resolve(payload, name)
        if (forwarded != null && forwarded.size <= MAX_DNS_RESPONSE) return forwarded
        return parsed?.let { DnsPacket.buildServfailResponse(payload, it) }
    }

    private fun shouldCountAdBlock(domain: String): Boolean {
        if (domain.isEmpty()) return false
        val now = System.currentTimeMillis()
        synchronized(lastAdCounted) {
            val last = lastAdCounted[domain]
            if (last != null && now - last < AD_COUNT_DEDUPE_MS) return false
            lastAdCounted[domain] = now
            if (lastAdCounted.size > 500) {
                lastAdCounted.entries.removeIf { now - it.value > AD_COUNT_DEDUPE_MS * 4 }
            }
            return true
        }
    }

    private fun serverHost(): String? {
        val url = AppRepository.enrollment.value?.serverUrl ?: return null
        return try {
            URI(url).host?.lowercase(Locale.ROOT)
        } catch (_: Exception) {
            null
        }
    }

    private fun refreshUpstreams() {
        try {
            val manager = getSystemService(ConnectivityManager::class.java) ?: return
            val result = LinkedHashSet<InetAddress>()
            for (network in manager.allNetworks) {
                val capabilities = manager.getNetworkCapabilities(network)
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) continue
                val properties = manager.getLinkProperties(network) ?: continue
                for (address in properties.dnsServers) {
                    if (address.isLoopbackAddress || address.isAnyLocalAddress) continue
                    if (isVirtualDns(address)) continue
                    result.add(address)
                }
            }
            val provider = DevicePermissions.privateDnsStatus(applicationContext).serverName
            if (net.opcontrol.parental.core.FamilyDns.isFamilyProvider(provider)) AppRepository.setFamilyDnsProvider(provider.orEmpty())
            val chosen = net.opcontrol.parental.core.FamilyDns.upstreams(
                AppRepository.familyDnsProvider(), result.toList()
            ) { InetAddress.getByName(it) }
            if (chosen.isNotEmpty()) {
                upstreams = chosen
            }
        } catch (ex: Exception) {
            Log.d(TAG, "Could not read upstream DNS servers: ${ex.message}")
        }
    }

    private fun isVirtualDns(address: InetAddress): Boolean {
        val text = address.hostAddress?.lowercase(Locale.ROOT) ?: return false
        return text == VIRTUAL_DNS_IPV4 || text == VIRTUAL_DNS_IPV6
    }

    private fun notifyBlocked(domain: String) {
        if (domain.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(lastNotified) {
            if (now - lastAnyNotification < 2_000L) return
            val last = lastNotified[domain]
            if (last != null && now - last < 15_000L) return
            lastAnyNotification = now
            lastNotified[domain] = now
            if (lastNotified.size > 200) {
                lastNotified.entries.removeIf { now - it.value > 600_000L }
            }
        }
        try {
            val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val contentIntent = PendingIntent.getActivity(this, 0, launchIntent, pendingFlags)
            val notification = Notification.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(localized.getString(R.string.app_name))
                .setContentText(localized.getString(R.string.website_blocked, domain))
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
            getSystemService(NotificationManager::class.java).notify(BLOCKED_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
        }
    }

    /** The tunnel ended by itself: build a new one, or turn the filter off so DNS keeps working. */
    private fun restartTunnel() {
        if (stopping || !isRunning) return
        closeTunnel()
        if (!startVpn()) stopVpn(reportRevoked = false)
    }

    private fun closeTunnel() {
        isRunning = false
        AppRepository.setVpnActive(false)
        for (closeable in listOf(input, output, tun)) {
            try {
                closeable?.close()
            } catch (_: Exception) {
            }
        }
        input = null
        output = null
        tun = null
        readerThread?.interrupt()
        upstreamThread?.interrupt()
        readerThread = null
        upstreamThread = null
        executor?.shutdownNow()
        executor = null
        forwarder = null
    }

    private fun stopVpn(reportRevoked: Boolean) {
        if (stopping && !isRunning && tun == null) return
        val wasRunning = isRunning
        stopping = true
        if (reportRevoked && wasRunning) {
            try {
                if (AppRepository.setupCompleted() && AppRepository.isVpnArmed()) {
                    AppRepository.setVpnArmed(false)
                    AppRepository.enqueueTamper(
                        TamperEventDto("dns-settings-changed", "vpn-revoked", Instant.now().toString())
                    )
                }
            } catch (_: Exception) {
            }
        }
        restartHandler.removeCallbacksAndMessages(null)
        closeTunnel()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
        if (manager.getNotificationChannel(VPN_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                VPN_CHANNEL_ID,
                localized.getString(R.string.vpn_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                ALERT_CHANNEL_ID,
                localized.getString(R.string.warning_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = PendingIntent.getActivity(this, 0, launchIntent, pendingFlags)
        val builder = Notification.Builder(this, VPN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(localized.getString(R.string.vpn_notification_title))
            .setContentText(localized.getString(R.string.vpn_notification_text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    private fun refreshNotification() {
        try {
            if (isRunning) {
                getSystemService(NotificationManager::class.java).notify(VPN_NOTIFICATION_ID, buildNotification())
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "OpControlDnsVpn"
        private const val VPN_CHANNEL_ID = "opcontrol_vpn"
        private const val ALERT_CHANNEL_ID = "opcontrol_alerts"
        private const val VPN_NOTIFICATION_ID = 1003
        private const val BLOCKED_NOTIFICATION_ID = 1004
        private const val VIRTUAL_IPV4 = "10.111.222.1"
        private const val VIRTUAL_DNS_IPV4 = "10.111.222.2"
        private const val VIRTUAL_IPV6 = "fd00:2:0:1::1"
        private const val VIRTUAL_DNS_IPV6 = "fd00:2:0:1::2"
        private const val RESTART_DELAY_MS = 1_000L
        private const val TUN_MTU = 8192
        private const val MAX_PACKET_SIZE = 8192
        private const val WORKER_THREADS = 4
        private const val MAX_DNS_RESPONSE = 8_000
        private const val UPSTREAM_REFRESH_MS = 15_000L
        private const val AD_COUNT_DEDUPE_MS = 10_000L

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var instance: DnsVpnService? = null

        fun start(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, DnsVpnService::class.java)
            try {
                appContext.startForegroundService(intent)
            } catch (_: Exception) {
            }
        }

        fun ensureStarted(context: Context) {
            val appContext = context.applicationContext
            if (!AppRepository.isEnrolled()) return
            if (isRunning) return
            if (!DevicePermissions.hasVpnConsent(appContext)) return
            start(appContext)
        }

        fun stop(context: Context) {
            AppRepository.setVpnArmed(false)
            try {
                context.applicationContext.stopService(Intent(context.applicationContext, DnsVpnService::class.java))
            } catch (_: Exception) {
            }
        }

        fun refreshNotification() {
            instance?.refreshNotification()
        }

        /** The apps on the TV's Home changed: rebuild the filter only when that changes who is behind it. */
        fun onTvAppsChanged() {
            val service = instance ?: return
            service.restartHandler.post {
                if (isRunning && service.tvAppsOutsideFilter() != service.tvExcluded) service.restartTunnel()
            }
        }
    }
}
