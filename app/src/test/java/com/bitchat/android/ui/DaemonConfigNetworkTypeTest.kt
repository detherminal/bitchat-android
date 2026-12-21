package com.bitchat.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DaemonConfigNetworkTypeTest {

    @Test
    fun `legacy numeric mainnet displays as mainnet`() {
        assertEquals("mainnet", normalizeDaemonNetworkType("0"))
    }

    @Test
    fun `numeric testnet and stagenet values keep their network`() {
        assertEquals("testnet", normalizeDaemonNetworkType("1"))
        assertEquals("stagenet", normalizeDaemonNetworkType("2"))
    }

    @Test
    fun `network names normalize case and whitespace`() {
        assertEquals("mainnet", normalizeDaemonNetworkType(" MainNet "))
        assertEquals("testnet", normalizeDaemonNetworkType("TESTNET"))
        assertEquals("stagenet", normalizeDaemonNetworkType("stagenet"))
    }
}
