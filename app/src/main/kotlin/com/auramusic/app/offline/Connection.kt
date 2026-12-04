package com.auramusic.app.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn

/** Whether the phone has really lost the internet, ignoring short drops. */
object Connection {
    /** How long it has to stay gone before the app changes anything. */
    private const val GONE_FOR_MS = 4_000L
    private const val BACK_FOR_MS = 2_000L

    private val missing = MutableStateFlow(false)
    private var watching: StateFlow<Boolean>? = null

    @OptIn(FlowPreview::class)
    @Synchronized
    fun offline(context: Context): StateFlow<Boolean> {
        watching?.let { return it }
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)

        fun usable(capabilities: NetworkCapabilities?) =
            capabilities != null &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        missing.value = !usable(manager.getNetworkCapabilities(manager.activeNetwork))
        runCatching {
            manager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                        missing.value = !usable(capabilities)
                    }

                    override fun onLost(network: Network) {
                        missing.value = true
                    }
                },
            )
        }.onFailure { missing.value = false }

        return missing
            .debounce { gone -> if (gone) GONE_FOR_MS else BACK_FOR_MS }
            .distinctUntilChanged()
            .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, missing.value)
            .also { watching = it }
    }
}
