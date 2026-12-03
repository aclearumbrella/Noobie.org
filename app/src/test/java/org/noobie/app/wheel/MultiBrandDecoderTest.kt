package org.noobie.app.wheel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.noobie.app.ble.ReadOnlyRequests
import org.noobie.app.wheel.Bytes.hex

/**
 * Real packets recorded from real wheels (from WheelLog's tests, GPL-3.0), with the numbers
 * WheelLog reads from them. Noobie's decoders must read the same numbers.
 * Run in Android Studio: right-click this file > Run 'MultiBrandDecoderTest'.
 */
class MultiBrandDecoderTest {

    private fun feed(d: WheelDecoder, vararg packets: String): List<Boolean> = packets.map { d.decode(hex(it)) }

    @Test
    fun begode2020Board() {
        val d = GotwayDecoder("GotWay_1234", clock = { 1000L })
        val results = feed(d,
            "55AA19C1000000000000008CF0000001FFF80018",
            "5A5A5A5A55AA000060D248001C20006400010007",
            "000804185A5A5A5A",
        )
        val w = d.data
        assertEquals(65.93, w.voltage, 0.001)
        assertFalse(w.voltageKnown) // older board: 67 V scale only
        assertEquals(24, w.temperatureC.toInt())
        assertEquals(24.786, w.totalKm, 0.001)
        assertEquals(100, w.batteryPercent)
        assertEquals(0.0, w.speedKmh, 0.001)
        assertEquals(-1, w.loadPercent) // no PWM from this board
    }

    @Test
    fun begodeNewBoard() {
        val d = GotwayDecoder("Begode", clock = { 1000L })
        val results = feed(d,
            "55aa17750538007602eefb64f494148100090018",
            "5a5a5a5a55aa0032000004b10000000013880000",
            "000001005a5a5a5a55aa00000000000000000000",
            "00000000000003005a5a5a5a55aa003c278c4900",
            "1c2000c800000000001204185a5a5a5a55aa022c",
            "000000000000000000000000000007185a5a5a5a",
            "55aa17750538007602eefb64f494148100090018",
            "5a5a5a5a55aa0032000004b10000000013880000",
            "000001005a5a5a5a55aa00000000000000000000",
            "00000000000003005a5a5a5a55aa003c278c4900",
            "1c2000c800000000001204185a5a5a5a55aa022c",
            "000000000000000000000000000007185a5a5a5a",
        )
        val w = d.data
        assertEquals(48.1, w.speedKmh, 0.05)
        assertEquals(27, w.temperatureC.toInt())
        assertEquals(120.10, w.voltage, 0.001)
        assertTrue(w.voltageKnown)
        assertEquals(5.56, w.currentA, 0.001)
        assertEquals(0.75, w.tripKm, 0.001)
        assertEquals(3942.284, w.totalKm, 0.001)
        assertEquals(55, w.batteryPercent)
    }

    @Test
    fun veteranOldBoardSherman() {
        val d = VeteranDecoder("LK1234", clock = { 1000L })
        val results = feed(d,
            "DC5A5C2025D600003BF500003BF50000FFDE1399",
            "0DEF0000024602460000000000000000",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals(0.0, w.speedKmh, 0.001)
        assertEquals(50, w.temperatureC.toInt())
        assertEquals(96.86, w.voltage, 0.001)
        assertEquals(15.349, w.tripKm, 0.001)
        assertEquals(15.349, w.totalKm, 0.001)
        assertEquals(90, w.batteryPercent)
        assertEquals("000.0.00", w.firmware)
        assertEquals("Sherman", w.model)
    }

    @Test
    fun veteranNewBoard() {
        val d = VeteranDecoder("LK1234", clock = { 1000L })
        val results = feed(d,
            "DC5A5C20238A0112121A00004D450005064611F2",
            "0E1000000AF00AF0041B000300000000",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals(27.4, w.speedKmh, 0.001)
        assertEquals(45, w.temperatureC.toInt())
        assertEquals(90.98, w.voltage, 0.001)
        assertEquals(4.634, w.tripKm, 0.001)
        assertEquals(347.461, w.totalKm, 0.001)
        assertEquals(60, w.batteryPercent)
        assertEquals("001.0.51", w.firmware)
        assertEquals("Sherman", w.model)
    }

    @Test
    fun veteranAbrams() {
        val d = VeteranDecoder("LK1234", clock = { 1000L })
        val results = feed(d,
            "dc5a5c202719022208af000008af00000005102c",
            "0e1000000af00af007d3000100091851",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals(54.6, w.speedKmh, 0.001)
        assertEquals(41, w.temperatureC.toInt())
        assertEquals(100.09, w.voltage, 0.001)
        assertEquals(2.223, w.tripKm, 0.001)
        assertEquals(2.223, w.totalKm, 0.001)
        assertEquals(100, w.batteryPercent)
        assertEquals("002.0.03", w.firmware)
        assertEquals("Abrams", w.model)
    }

    @Test
    fun veteranPattonCrc() {
        val d = VeteranDecoder("LK1234", clock = { 1000L })
        val results = feed(d,
            "dc5a5c452abe00003edc00008562003500000b5c",
            "0dfe000002bc07d00fac000219fb0000006f0000",
            "80808080808004000014ffffffffff32ee029109",
            "df0fd303cb000000006f9a79c2",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals(0.0, w.speedKmh, 0.001)
        assertEquals(29, w.temperatureC.toInt())
        assertEquals(109.42, w.voltage, 0.001)
        assertEquals(16.092, w.tripKm, 0.001)
        assertEquals(3507.554, w.totalKm, 0.001)
        assertEquals(42, w.batteryPercent)
        assertEquals("004.0.12", w.firmware)
        assertEquals("Patton", w.model)
    }

    @Test
    fun veteranLynxCrc() {
        val d = VeteranDecoder("LK1234", clock = { 1000L })
        val results = feed(d,
            "dc5a5c53391b000006d000000770000000260bcc",
            "0e08000000fa00c8138c00b4000b014c80c80000",
            "808080808080010008808080800fee0fee0fee0f",
            "ee0fef0fe80fef0fef0ff00ff00ff00fea0fef0f",
            "ef0fefdab22518",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals(0.0, w.speedKmh, 0.001)
        assertEquals(30, w.temperatureC.toInt())
        assertEquals(146.19, w.voltage, 0.001)
        assertEquals(1.744, w.tripKm, 0.001)
        assertEquals(1.904, w.totalKm, 0.001)
        assertEquals(94, w.batteryPercent)
        assertEquals("005.0.04", w.firmware)
        assertEquals("Lynx", w.model)
    }

    @Test
    fun veteranOryx() {
        val d = VeteranDecoder("LK1234", clock = { 1000L })
        val results = feed(d,
            "dc5a5c533e76000030100002a309000f00000a77",
            "047b000007d007d01f4300a0e43e000080c80000",
            "8080808080800500000000002a0ed30ed30ed30e",
            "d30ed30ece0ed30ed30ed30ed20ed30ece0ed20e",
            "d30ed34694a2cf",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals(0.0, w.speedKmh, 0.001)
        assertEquals(26, w.temperatureC.toInt())
        assertEquals(159.9, w.voltage, 0.001)
        assertEquals(143.376, w.tripKm, 0.001)
        assertEquals(1024.777, w.totalKm, 0.001)
        assertEquals(62, w.batteryPercent)
        assertEquals("008.0.03", w.firmware)
        assertEquals("Oryx", w.model)
    }

    @Test
    fun nosfetAero() {
        val d = VeteranDecoder("LK1234", clock = { 1000L })
        val results = feed(d,
            "dc5a5c533124000007f700000a5900000002102b",
            "04ad0000015e00c8a8f60780000200c580c80000",
            "8080808080800228808064808010661066106610",
            "6610661066106510661067106710671066106610",
            "661066ce555677",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals(0.0, w.speedKmh, 0.001)
        assertEquals(41, w.temperatureC.toInt())
        assertEquals(125.8, w.voltage, 0.001)
        assertEquals(2.039, w.tripKm, 0.001)
        assertEquals(2.649, w.totalKm, 0.001)
        assertEquals(100, w.batteryPercent)
        assertEquals("043.2.54", w.firmware)
        assertEquals("Nosfet Aero", w.model)
    }

    @Test
    fun inmotionV9() {
        val d = InmotionV2Decoder("V9-E00055CC", clock = { 1000L })
        val results = feed(d,
            "aaaa11088201020c0101010095",
            "aaaa11178202413134323139353041303030343635460000000000fd",
            "aaaa11388206222800040719000802212600080101000902230a0004010a0002012401000102010001012501000102010001012f0500050101000000b8",
            "aaaa142ca0202a000000071900089411a00f9511000058020064641a020a28646428d0071e32010001012501053015009c",
            "aaaa142b900001162617000000c59d4980520367003100cdc9c9c9060000005d0000000000000044000000ca010000cf",
            "aaaa14199191620000c1a216008bc301006ffe000037890200ffffd5fe55",
            "aaaa1457843e1e0c000000000000000000afffc30000000000ffffd7fe000000000600000000009a17191670178510a00f401f401fa00fa00f983a00000000cdc900ceb0cec8ceb03a6400000000004900000000000000000000003f",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals("Inmotion V9", w.model)
        assertEquals(0.0, w.speedKmh, 0.001)
        assertEquals(29, w.temperatureC.toInt())
        assertEquals(25.0, w.temperature2C!!, 0.001)
        assertEquals(42.29, w.wheelSpeedLimitKmh, 0.001)
        assertEquals(77.42, w.voltage, 0.001)
        assertEquals(0.12, w.currentA, 0.001)
        assertEquals(0.06, w.tripKm, 0.001)
        assertEquals(252.33, w.totalKm, 0.001)
        assertEquals(58, w.batteryPercent)
    }

    @Test
    fun inmotionV11() {
        val d = InmotionV2Decoder("V11-1480CA12", clock = { 1000L })
        val results = feed(d,
            "AAAA110882010206010201009C",
            "AAAA11178202313438304341313232323037303032420000000000FD",
            "AAAA111D820622080004030F000602214000010110000602230D00010107000001F3",
            "AAAA141AA0207C15C800106464140000000058020000006400001500100010",
            "AAAA142B900001142614000000803E498AE00FB209D109CEB000C7DF010000BE720000AB1300008F040000AB0600004C",
            "AAAA141991E86C000066191C002DB2040064E60000974D050000C7DF01A4",
            "AAAA143184E61EEB0561094A11AE04A004DF01402958CBB000CE004A010000D4FF7C15641900000000492B00000000000000000000C6",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals("Inmotion V11", w.model)
        assertEquals(24.01, w.speedKmh, 0.001)
        assertEquals(27, w.temperatureC.toInt())
        assertEquals(30.0, w.temperature2C!!, 0.001)
        assertEquals(55.0, w.wheelSpeedLimitKmh, 0.001)
        assertEquals(79.1, w.voltage, 0.001)
        assertEquals(15.15, w.currentA, 0.001)
        assertEquals(4.79, w.tripKm, 0.001)
        assertEquals(278.8, w.totalKm, 0.001)
        assertEquals(88, w.batteryPercent)
    }

    @Test
    fun inmotionV12() {
        val d = InmotionV2Decoder("V12-A0311", clock = { 1000L })
        val results = feed(d,
            "aaaa110882010207010103009c",
            "aaaa11178202413033313135353133303030393733300000000000fb",
            "aaaa111d820622700002042000060221180004017d000602232400010203000402bc",
            "aaaa142b900001082608000000c1b55622330000000000cdceb0ce0000000000000000000000000000000008000000ce",
            "aaaa1419916350000074471800d1140400c68e00007d350200b0ce000039",
            "aaaa144384ae24600479135909c61536085a0b00003f000000eb003700a5aa21b61f50463b1b581b000000000000ddd900dfe5e4b0f9646400000000490800000000000000000000dd",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals("Inmotion V12 HS", w.model)
        assertEquals(49.85, w.speedKmh, 0.001)
        assertEquals(45, w.temperatureC.toInt())
        assertEquals(41.0, w.temperature2C!!, 0.001)
        assertEquals(69.71, w.wheelSpeedLimitKmh, 0.001)
        assertEquals(93.9, w.voltage, 0.001)
        assertEquals(11.2, w.currentA, 0.001)
        assertEquals(0.55, w.tripKm, 0.001)
        assertEquals(205.79, w.totalKm, 0.001)
        assertEquals(86, w.batteryPercent)
    }

    @Test
    fun inmotionV13() {
        val d = InmotionV2Decoder("V13-A0311", clock = { 1000L })
        val results = feed(d,
            "aaaa1108820102080101010091",
            "aaaa111782024130333131364231383030303130343600000000008a",
            "aaaa112f8206223a000005030008022115000002cf000802230a0002020000050224070001010200010125070001010200010172",
            "aaaa142b9000010126010000004390a7d5010251000701cdcec9d000000000080000000000000004000000070000006c",
            "aaaa1419915e010000b7660000500900008c0600002d8b0000c9d000007e",
            "aaaa145984092f3807000036003735000025130f27b108111d4203b00664fee703050000000000f225e225204e28233421401f401f204e401f709400000000cdccc9d1b0d10000b0286400000000004910000000000000001800000000b3",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals("Inmotion V13", w.model)
        assertEquals(136.23, w.speedKmh, 0.001)
        assertEquals(29, w.temperatureC.toInt())
        assertEquals(28.0, w.temperature2C!!, 0.001)
        assertEquals(90.0, w.wheelSpeedLimitKmh, 0.001)
        assertEquals(120.41, w.voltage, 0.001)
        assertEquals(18.48, w.currentA, 0.001)
        assertEquals(4.901, w.tripKm, 0.001)
        assertEquals(3.5, w.totalKm, 0.001)
        assertEquals(97, w.batteryPercent)
    }

    @Test
    fun inmotionV14() {
        val d = InmotionV2Decoder("V14-A0321", clock = { 1000L })
        val results = feed(d,
            "aaaa1108820102090201010093",
            "aaaa1117820241303332313743304230303131323245000000000084",
            "aaaa11418206223c00060503000802212800000301000902230100000208000201240200000501000204260200000501000204250200000501000204270200000501000204eb",
            "aaaa142b9000011d261d00000044c5895e2c08ac049205d0d1cbd0510000001e0f0000fc010000070100003401000051",
            "aaaa1419911d9c000059293800d01106007134010097110600cbd051001c",
            "aaaa1459847c334000000000002c0800009900430866004f002700efff6400bfff5e0000000000a5aa26a4261027581b581b401f401f401f401fb88800000000cdcfcad0b0d00000b0cc640000000000491000000000000000000000000064",
        )
        assertTrue(results.last())
        val w = d.data
        assertEquals("Inmotion V14 50S", w.model)
        assertEquals(20.92, w.speedKmh, 0.001)
        assertEquals(29, w.temperatureC.toInt())
        assertEquals(31.0, w.temperature2C!!, 0.001)
        assertEquals(70.0, w.wheelSpeedLimitKmh, 0.001)
        assertEquals(131.8, w.voltage, 0.001)
        assertEquals(0.64, w.currentA, 0.001)
        assertEquals(0.94, w.tripKm, 0.001)
        assertEquals(399.65, w.totalKm, 0.001)
        assertEquals(99, w.batteryPercent)
    }

    @Test
    fun v11EscapedBytesAreUnescaped() {
        // A V11 that already knows it is a V11 with the old layout; message contains A5-escaped bytes.
        val d = InmotionV2Decoder("V11-X", clock = { 1000L })
        feed(d, "AAAA110882010206010201009C") // car type: V11
        feed(d, "aaaa111d820622080004030F000602214000010110000602230D00010107000001F3".uppercase()) // versions: 1.1 = old layout
        assertTrue(d.decode(hex("aaaa143184a5aa1e8100640b1301650059001504a0234cc0b000ce00180000007c007c1564190000d1d3492b00000000000000000000a5a5")))
        assertEquals(29.16, d.data.speedKmh, 0.001)
        assertEquals(78.50, d.data.voltage, 0.001)
        assertEquals(76, d.data.batteryPercent)
    }

    @Test
    fun inmotionAsksForModelFirstThenLiveData() {
        val d = InmotionV2Decoder("V9-E00055CC", clock = { 0L })
        assertTrue(d.nextRequest(1_000)!!.contentEquals(InmotionV2Requests.carType()))
        // too soon: nothing
        assertEquals(null, d.nextRequest(1_050))
        feed(d, "aaaa11088201020c0101010095") // car type: V9
        assertTrue(d.nextRequest(1_300)!!.contentEquals(InmotionV2Requests.realTime()))
    }

    @Test
    fun inmotionLiveDataIgnoredUntilModelKnown() {
        val d = InmotionV2Decoder("V9-E00055CC", clock = { 0L })
        assertFalse(d.decode(hex("aaaa1457843e1e0c000000000000000000afffc30000000000ffffd7fe000000000600000000009a17191670178510a00f401f401fa00fa00f983a00000000cdc900ceb0cec8ceb03a6400000000004900000000000000000000003f")))
    }

    @Test
    fun inmotionRequestsAreExactlyWhatWheelLogSends() {
        assertEquals("AAAA1102020110", InmotionV2Requests.carType().toHexString())
        assertEquals("AAAA1102020617", InmotionV2Requests.versions().toHexString())
        assertEquals("AAAA14010411", InmotionV2Requests.realTime().toHexString())
        assertEquals("AAAA14011104", InmotionV2Requests.totalStats().toHexString())
    }

    @Test
    fun allowListAcceptsOnlyQuestions() {
        InmotionV2Requests.all.forEach { assertTrue(ReadOnlyRequests.isAllowed(it)) }
        assertTrue(ReadOnlyRequests.isAllowed(org.noobie.app.ble.KingSongRequests.nameRequest()))
        // An Inmotion "light on" command (a setting) must be blocked.
        assertFalse(ReadOnlyRequests.isAllowed(hex("AAAA1403604001") + byteArrayOf(0x36)))
        // A Begode beep / Veteran light command must be blocked.
        assertFalse(ReadOnlyRequests.isAllowed("b".toByteArray()))
        assertFalse(ReadOnlyRequests.isAllowed("SetLightON".toByteArray()))
    }

    @Test
    fun sniffingFindsBegodeAndVeteran() {
        val b = SniffingDecoder("GotWay_1234", LoadModel(), clock = { 1000L })
        val nb = listOf("55aa17750538007602eefb64f494148100090018", "5a5a5a5a55aa0032000004b10000000013880000")
        nb.forEach { b.decode(hex(it)) }
        assertEquals("Begode", b.brand)
        val v = SniffingDecoder("LK2000", LoadModel(), clock = { 1000L })
        v.decode(hex("DC5A5C20238A0112121A00004D450005064611F2"))
        v.decode(hex("0E1000000AF00AF0041B000300000000"))
        assertEquals("Veteran", v.brand)
        assertEquals(27.4, v.data.speedKmh, 0.001)
    }

    @Test
    fun decoderChosenByChannelAndName() {
        assertTrue(Decoders.create(Decoders.Channel.FFE1, "KSN-S18Pro+--5909", LoadModel()) is KingSongDecoder)
        assertTrue(Decoders.create(Decoders.Channel.FFE1, "GotWay_59", LoadModel()) is SniffingDecoder)
        assertTrue(Decoders.create(Decoders.Channel.NORDIC_UART, "V9-E00055CC", LoadModel()) is InmotionV2Decoder)
        assertTrue(Decoders.create(Decoders.Channel.NORDIC_UART, "V13PRO-1234", LoadModel()) is InmotionV2Decoder)
        assertEquals(null, Decoders.create(Decoders.Channel.NORDIC_UART, "NOTEBOT", LoadModel()))
        assertEquals(null, Decoders.create(Decoders.Channel.OTHER, "V8F-1234", LoadModel()))
    }

    private fun ByteArray.toHexString() = joinToString("") { String.format("%02X", it) }

    @Test
    fun impossibleVoltageIsIgnored() {
        // A V9 once showed 37 V (20-cell pack, about 75 V) while parked: it must not reach Safe speed.
        val d = InmotionV2Decoder("V9-E00055CC", clock = { 1000L })
        feed(d, "aaaa11088201020c0101010095") // car type: V9
        val good = "aaaa1457843e1e0c000000000000000000afffc30000000000ffffd7fe000000000600000000009a17191670178510a00f401f401fa00fa00f983a00000000cdc900ceb0cec8ceb03a6400000000004900000000000000000000003f"
        feed(d, good)
        assertEquals(77.42, d.data.voltage, 0.001)
        // Same message with the voltage changed to 37.03 V (0x0E77) and the check byte fixed
        val body = hex(good).copyOfRange(2, hex(good).size - 1)
        body[3] = 0x77; body[4] = 0x0E
        var x = 0
        for (v in body) x = x xor (v.toInt() and 0xFF)
        d.decode(byteArrayOf(0xAA.toByte(), 0xAA.toByte()) + body + byteArrayOf(x.toByte()))
        assertEquals(77.42, d.data.voltage, 0.001)  // kept the last real voltage
        assertFalse(d.data.voltageKnown)
    }

    @Test
    fun correctedSpeedAndDistance() {
        val w = WheelData(speedKmh = 40.0, tripKm = 10.0, totalKm = 100.0, topSpeedKmh = 41.0)
        val c = w.corrected(0.912)
        assertEquals(36.48, c.speedKmh, 1e-9)
        assertEquals(9.12, c.tripKm, 1e-9)
        assertEquals(0.912, c.speedFactor, 1e-9)
        assertTrue(w.corrected(1.0) === w)
    }

    @Test
    fun wheelAppNumberRoundsDown() {
        // Real limit 23 mph on a wheel that reads 9.7 % high: set 25 in the wheel's own app
        assertEquals(25, org.noobie.app.alerts.RideAlerts.wheelAppNumber(23.0, 0.912))
        assertEquals(23, org.noobie.app.alerts.RideAlerts.wheelAppNumber(23.0, 1.0))
    }
}
