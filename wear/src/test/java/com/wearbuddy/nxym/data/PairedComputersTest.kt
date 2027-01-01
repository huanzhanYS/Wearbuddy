package com.wearbuddy.nxym.data

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class PairedComputersTest {
    @Test fun phonesCloudAndUnknownClientsNeverAppearAsComputers() {
        val result = parsePairedComputers(JSONObject("""{"devices":[
            {"deviceId":"phone","deviceType":"mobile","deviceName":"HUAWEI Mate 70"},
            {"deviceId":"cloud","deviceType":"cloud"},
            {"deviceId":"unknown","deviceType":"other"},
            {"deviceId":"pc","deviceType":"local","deviceName":"Laptop","onlineFlag":true},
            {"deviceId":"offline","deviceType":"desktop","remoteViewFlag":2}
        ]}"""))
        assertEquals(listOf("pc", "offline"), result.map { it.id })
        assertEquals("Laptop", result.first().name)
        assertTrue(result.first().online)
        assertFalse(result.last().remoteAllowed)
    }
    @Test fun duplicateRecordsAndMissingIdsAreIgnored() {
        val result = parsePairedComputers(JSONObject("""{"devices":[
            {"deviceId":"pc","deviceType":"pc"},{"deviceId":"pc","deviceType":"pc"},{"deviceType":"pc"}
        ]}"""))
        assertEquals(1, result.size)
    }
}
