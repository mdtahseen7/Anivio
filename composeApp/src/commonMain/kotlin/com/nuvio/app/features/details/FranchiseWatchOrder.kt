package com.nuvio.app.features.details

import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.ANILIST_MEDIA_CARD_FIELDS
import com.nuvio.app.core.anilist.AniListMediaDetail
import com.nuvio.app.core.anilist.toMetaPreview
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.home.MetaPreview
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

enum class FranchiseRelationKind { Prequel, Sequel, SideStory, SpinOff, Recap }

data class FranchiseRelation(val title: MetaPreview, val kind: FranchiseRelationKind)

internal data class FranchiseEntry(
    val title: MetaPreview,
    val extra: FranchiseRelationKind? = null,
)

internal data class FranchiseWatchOrder(
    val main: List<FranchiseEntry>,
    val extras: List<FranchiseEntry>,
)

internal fun AniListMediaDetail.franchiseRelations(): List<FranchiseRelation> =
    relations?.edges.orEmpty().mapNotNull { edge ->
        val kind = when (edge.relationType) {
            "PREQUEL" -> FranchiseRelationKind.Prequel
            "SEQUEL" -> FranchiseRelationKind.Sequel
            "SIDE_STORY" -> FranchiseRelationKind.SideStory
            "SPIN_OFF" -> FranchiseRelationKind.SpinOff
            "SUMMARY" -> FranchiseRelationKind.Recap
            else -> return@mapNotNull null
        }
        val title = edge.node?.takeUnless { it.isAdult || it.type == "MANGA" || it.format in setOf("MANGA", "NOVEL", "ONE_SHOT", "MUSIC") }
            ?.toMetaPreview() ?: return@mapNotNull null
        FranchiseRelation(title, kind)
    }.distinctBy { it.title.id to it.kind }

internal fun buildFranchiseWatchOrder(
    current: MetaPreview,
    relations: Map<String, List<FranchiseRelation>>,
): FranchiseWatchOrder? {
    val titles = relations.values.flatten().associate { it.title.id to it.title } + (current.id to current)
    val extrasByParent = relations.mapValues { (_, edges) ->
        edges.filter { it.kind != FranchiseRelationKind.Prequel && it.kind != FranchiseRelationKind.Sequel }
    }
    val extraIds = extrasByParent.values.flatten().map { it.title.id }.toSet()
    val before = mutableMapOf<String, MutableSet<String>>()
    val after = mutableMapOf<String, MutableSet<String>>()
    for ((id, edges) in relations) {
        for (edge in edges) {
            val other = edge.title.id
            val (first, second) = when (edge.kind) {
                FranchiseRelationKind.Prequel -> other to id
                FranchiseRelationKind.Sequel -> id to other
                else -> continue
            }
            if (first in extraIds || second in extraIds || first !in titles || second !in titles) continue
            after.getOrPut(first) { mutableSetOf() }.add(second)
            before.getOrPut(second) { mutableSetOf() }.add(first)
        }
    }
    val connected = mutableSetOf(current.id)
    val queue = ArrayDeque(listOf(current.id))
    while (queue.isNotEmpty()) {
        val id = queue.removeFirst()
        for (neighbor in before[id].orEmpty() + after[id].orEmpty()) {
            if (connected.add(neighbor)) queue.addLast(neighbor)
        }
    }
    if (connected.size < 2) return null

    // Only publish one sequence when the relationships determine a unique order.
    val remaining = connected.toMutableSet()
    val ordered = mutableListOf<String>()
    while (remaining.isNotEmpty()) {
        val next = remaining.singleOrNull { id -> before[id].orEmpty().none { it in remaining } } ?: return null
        remaining.remove(next)
        ordered.add(next)
    }
    return FranchiseWatchOrder(
        main = ordered.map { FranchiseEntry(titles.getValue(it)) },
        extras = ordered.flatMap { extrasByParent[it].orEmpty() }
            .sortedBy { it.kind != FranchiseRelationKind.Recap }
            .distinctBy { it.title.id }
            .map { FranchiseEntry(it.title, it.kind) },
    )
}

/** Each request reaches two steps further along the story, so this covers what six single steps did. */
private const val FRANCHISE_MAX_ROUNDS = 3
private const val FRANCHISE_BATCH_SIZE = 8

internal suspend fun loadFranchiseWatchOrder(
    current: MetaPreview,
    initial: List<FranchiseRelation>,
): FranchiseWatchOrder? {
    val graph = linkedMapOf(current.id to initial)
    val checked = mutableSetOf(current.id)
    repeat(FRANCHISE_MAX_ROUNDS) {
        val order = buildFranchiseWatchOrder(current, graph) ?: return null
        val pending = order.main.map { it.title.id }.filterNot { it in checked }.take(FRANCHISE_BATCH_SIZE)
        if (pending.isEmpty()) return order
        checked.addAll(pending)
        val ids = pending.mapNotNull(::parseAniListMediaId).sorted()
        if (ids.isEmpty()) return order
        val result = AniListClient.query(
            query = FRANCHISE_QUERY,
            variables = buildJsonObject { put("ids", JsonArray(ids.map { JsonPrimitive(it) })) },
            cacheTtlMs = 7 * 24 * 60 * 60_000L,
            persistPublicResponse = true,
        )
        val nodes = result["Page"]?.jsonObject?.get("media") as? JsonArray ?: return order
        val related = readFranchiseRelations(nodes)
        graph.putAll(related.filterKeys { it !in graph })
        checked.addAll(related.keys)
    }
    return buildFranchiseWatchOrder(current, graph)
}

/** The relations of each title in [nodes], and of the prequels and sequels they lead to. */
internal fun readFranchiseRelations(nodes: JsonArray): Map<String, List<FranchiseRelation>> = buildMap {
    fun read(fields: JsonObject, isRequested: Boolean) {
        val edges = ((fields["relations"] as? JsonObject)?.get("edges") as? JsonArray) ?: return
        val detail = AniListClient.json.decodeFromJsonElement(AniListMediaDetail.serializer(), fields)
        val key = "anilist:${detail.id}"
        val relations = detail.franchiseRelations()
        if (isRequested || key !in this) put(key, relations)
        if (!isRequested) return
        // Only the story line is followed. What a side story is related to says nothing about its order.
        val storyLine = relations
            .filter { it.kind == FranchiseRelationKind.Prequel || it.kind == FranchiseRelationKind.Sequel }
            .mapNotNull { parseAniListMediaId(it.title.id) }
        edges.mapNotNull { (it as? JsonObject)?.get("node") as? JsonObject }
            .filter { (it["id"] as? JsonPrimitive)?.intOrNull in storyLine }
            .forEach { read(it, isRequested = false) }
    }
    nodes.forEach { node -> (node as? JsonObject)?.let { read(it, isRequested = true) } }
}

private val FRANCHISE_QUERY = """
    query Franchise(${'$'}ids: [Int]) {
        Page(perPage: 8) {
            media(id_in: ${'$'}ids, type: ANIME) {
                id
                relations {
                    edges {
                        relationType
                        node {
                            $ANILIST_MEDIA_CARD_FIELDS
                            relations { edges { relationType node { $ANILIST_MEDIA_CARD_FIELDS } } }
                        }
                    }
                }
            }
        }
    }
""".trimIndent()
