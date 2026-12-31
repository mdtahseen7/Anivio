package com.nuvio.app.features.party

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PartyDiscordInviteTest {
    private val host = PartyMember("host", "Host")
    private val party = ActiveParty(
        id = "p", code = "ABC234", memberId = "host", hostMemberId = "host", members = listOf(host),
        presence = emptyMap(), media = PartyMedia("series", "m", "series"), maxMembers = 2,
        connected = true, sharing = true,
    )

    @Test
    fun `the button and stream sharing are never on together`() {
        val open = party.withDiscordInvite(true)
        assertTrue(open.discordInvite)
        assertFalse(open.sharing)

        val shared = open.withSharing(true)
        assertTrue(shared.sharing)
        assertFalse(shared.discordInvite)

        assertEquals(party, party.withDiscordInvite(false))
        assertFalse(open.withDiscordInvite(false).sharing)
    }

    @Test
    fun `only a host with a free seat has a link`() {
        val open = party.withDiscordInvite(true)
        assertNotNull(open.discordInviteLink)
        assertNull(party.discordInviteLink)
        assertNull(open.copy(members = listOf(host, PartyMember("guest", "Guest"))).discordInviteLink)
        assertNull(open.copy(hostMemberId = "guest").discordInviteLink)
    }
}
