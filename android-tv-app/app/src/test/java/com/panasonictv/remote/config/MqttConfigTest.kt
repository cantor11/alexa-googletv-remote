package com.panasonictv.remote.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttConfigTest {

    @Test
    fun rejectsPlaceholdersAndAcceptsValidConfig() {
        val placeholder = MqttConfig(
            host = "TU_CLUSTER.ala.us-east-1.emqxsl.com",
            port = 8883,
            username = "tv_alexa",
            password = "TU_PASSWORD",
            topicPrefix = "panasonic/tv"
        )
        assertFalse(placeholder.isConfigured())

        val valid = MqttConfig(
            host = "abc123.ala.us-east-1.emqxsl.com",
            port = 8883,
            username = "tv_alexa",
            password = "StrongPassword123",
            topicPrefix = "/panasonic/tv/"
        )
        assertTrue(valid.isConfigured())
        assertEquals("ssl://abc123.ala.us-east-1.emqxsl.com:8883", valid.brokerUri)
        assertEquals("panasonic/tv/command", valid.commandTopic)
        assertEquals("panasonic/tv/status", valid.statusTopic)
        assertEquals("panasonic/tv/ack", valid.ackTopic)
    }
}
