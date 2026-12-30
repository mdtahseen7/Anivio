package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FranchiseWatchOrderTest {
    private val first = title(1)
    private val movie = title(2, "movie")
    private val second = title(3)
    private val recap = title(4, "movie")
    private val special = title(5)

    @Test
    fun movieCanBridgeSeasonsWhileRecapAndSideStoryStayOptional() {
        val result = assertNotNull(buildFranchiseWatchOrder(movie, mapOf(
            movie.id to listOf(relation(second, FranchiseRelationKind.Sequel), relation(first, FranchiseRelationKind.Prequel)),
            second.id to listOf(relation(special, FranchiseRelationKind.SideStory), relation(movie, FranchiseRelationKind.Prequel)),
            first.id to listOf(relation(recap, FranchiseRelationKind.Recap), relation(movie, FranchiseRelationKind.Sequel)),
        )))
        assertEquals(listOf(first, movie, second), result.main.map { it.title })
        assertEquals(
            listOf(recap to FranchiseRelationKind.Recap, special to FranchiseRelationKind.SideStory),
            result.extras.map { it.title to it.extra },
        )
    }

    @Test
    fun twoSequelsWithoutAnOrderDoNotProduceAGuess() {
        assertNull(buildFranchiseWatchOrder(first, mapOf(
            first.id to listOf(relation(movie, FranchiseRelationKind.Sequel), relation(second, FranchiseRelationKind.Sequel)),
        )))
    }

    @Test
    fun inconsistentRelationCycleDoesNotProduceAnOrder() {
        assertNull(buildFranchiseWatchOrder(first, mapOf(
            first.id to listOf(relation(second, FranchiseRelationKind.Sequel)),
            second.id to listOf(relation(first, FranchiseRelationKind.Sequel)),
        )))
    }

    private fun title(id: Int, type: String = "series") = MetaPreview("anilist:$id", type, "Title $id")
    private fun relation(title: MetaPreview, kind: FranchiseRelationKind) = FranchiseRelation(title, kind)
}
