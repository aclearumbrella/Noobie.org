package org.noobie.app.ble

import org.noobie.app.wheel.InmotionV2Requests

/**
 * The complete list of everything Noobie.org may ever send to any wheel.
 *
 * Safety rule: Noobie never changes a wheel setting. It may only send these exact
 * information requests (questions). Every outgoing packet is compared with this list
 * right before sending; anything else is blocked and logged.
 *
 *  - KingSong: "tell me your name" (newer KingSongs start streaming after it).
 *  - Inmotion V9/V11–V14: "what model are you", "what firmware", "send live data",
 *    "send total distance" (these wheels only send data when asked).
 *  - Begode/Gotway and Veteran: nothing; they stream on their own.
 */
object ReadOnlyRequests {

    /** True only for an exact, unmodified allow-listed request. */
    fun isAllowed(bytes: ByteArray): Boolean =
        KingSongRequests.isAllowed(bytes) || InmotionV2Requests.all.any { it.contentEquals(bytes) }
}
