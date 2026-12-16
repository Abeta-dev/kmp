package dev.abeta.kmp.storybook

import dev.abeta.kmp.actions.model.OpenDialogPayload
import dev.abeta.kmp.contracts.ButtonAtom
import dev.abeta.kmp.contracts.ButtonVariant
import dev.abeta.kmp.contracts.ComposedBlockSnippetData
import dev.abeta.kmp.contracts.ComposedNode
import dev.abeta.kmp.contracts.ComposedNodeKind
import dev.abeta.kmp.contracts.OverlayPresentation
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.contracts.SduiJson
import dev.abeta.kmp.contracts.SnippetTypes
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.layout.snippet.BuiltInSnippetModule
import dev.abeta.kmp.tokens.ColorAccessibility
import dev.abeta.kmp.tokens.ThemePreset
import dev.abeta.kmp.tokens.resolveColorTokens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StorybookCatalogTest {
    @Test
    fun `story catalog defines unique ids across all five categories`() {
        val entries = StoryCatalog.entries
        val uniqueIds = entries.map { it.id }.toSet()
        assertEquals(entries.size, uniqueIds.size)

        for (category in StoryCategory.entries) {
            assertTrue(entries.any { it.category == category }, "Missing category $category")
        }

        val expectedIds =
            setOf(
                StoryCatalog.STORY_SUPER_APP_DEMOS,
                StoryCatalog.STORY_INTRODUCTION,
                StoryCatalog.STORY_DESIGN_TOKENS,
                StoryCatalog.STORY_BUTTON,
                StoryCatalog.STORY_TEXT_TAG,
                StoryCatalog.STORY_TEXT_FIELD,
                StoryCatalog.STORY_MEDIA_FEEDBACK,
                StoryCatalog.STORY_CONTROLS_DATA,
                StoryCatalog.STORY_SELECTION_OTP,
                StoryCatalog.STORY_COMMERCE_FINTECH,
                StoryCatalog.STORY_FEEDBACK_TELEMETRY,
                StoryCatalog.STORY_PUSH_NOTIFICATIONS,
                StoryCatalog.STORY_SNIPPETS,
                StoryCatalog.STORY_PLAYGROUND,
                StoryCatalog.STORY_MOTION_STORE,
                StoryCatalog.STORY_LIVE_BFF,
                StoryCatalog.STORY_RESPONSIVE_BRIDGES,
                StoryCatalog.STORY_DISCOVERY_SEARCH,
                StoryCatalog.STORY_ANIMATION_NUDGES,
                StoryCatalog.STORY_SNIPPET_CRAFTER,
                StoryCatalog.STORY_E2E_JOURNEYS,
            )
        assertEquals(21, entries.size)
        assertEquals(expectedIds, uniqueIds)
        val atomStoryIds = entries.filter { it.category == StoryCategory.ATOMS }.map { it.id }.toSet()
        assertEquals(9, atomStoryIds.size)
        assertTrue(StoryCatalog.STORY_SELECTION_OTP in atomStoryIds)
        assertTrue(StoryCatalog.STORY_COMMERCE_FINTECH in atomStoryIds)
        assertTrue(StoryCatalog.STORY_FEEDBACK_TELEMETRY in atomStoryIds)
        assertTrue(StoryCatalog.STORY_PUSH_NOTIFICATIONS in atomStoryIds)
        assertEquals(StoryCatalog.STORY_INTRODUCTION, StoryCatalog.findById("unknown").id)
        assertEquals("7-in-1 Super-App Demos", StoryCatalog.findById(StoryCatalog.STORY_SUPER_APP_DEMOS).title)
    }

    @Test
    fun `super app demo catalog covers all 7 verticals and watch screen`() {
        val appIds = SuperAppDemoCatalog.apps.map { it.id }
        assertEquals(8, appIds.size)
        assertTrue("abeta-fresh" in appIds)
        assertTrue("abeta-bites" in appIds)
        assertTrue("abeta-pulse" in appIds)
        assertTrue("abeta-mart" in appIds)
        assertTrue("abeta-spark" in appIds)
        assertTrue("abeta-trade" in appIds)
        assertTrue("abeta-pay" in appIds)
        assertTrue("abeta-watch" in appIds)
        assertEquals("abeta-pay", appIds[6])
        assertEquals("abeta-watch", appIds[7])
        assertEquals("bites-home", SuperAppDemoCatalog.resolveInitialScreen("abeta-bites"))
        assertEquals("pay-home", SuperAppDemoCatalog.resolveInitialScreen("pay"))
        assertEquals("pay-home", SuperAppDemoCatalog.resolveInitialScreen("abeta-pay"))
        assertEquals("pay-transfer", SuperAppDemoCatalog.resolveInitialScreen("pay-transfer"))
        assertEquals("spark-deck", SuperAppDemoCatalog.resolveInitialScreen("spark-deck"))
        assertEquals("fresh-cart", SuperAppDemoCatalog.resolveInitialScreen("fresh-cart"))
        assertEquals("fresh-home", SuperAppDemoCatalog.resolveInitialScreen("unknown"))
        assertEquals("abeta-pay", SuperAppDemoCatalog.appForScreen("pay-receipt?stage=2").id)
        assertEquals("abeta-trade", SuperAppDemoCatalog.appForScreen("trade-po-track?stage=3").id)
    }

    @Test
    fun `all 7 vertical multi-step workflow screens decode cleanly through snippet registry`() {
        val registry = BuiltInSnippetModule.createDefaultRegistry()
        val pages: List<PageResponse> =
            listOf(
                SuperAppDemoCommercePages.freshHome(),
                SuperAppDemoFreshWorkflows.freshItemDetail(),
                SuperAppDemoFreshWorkflows.freshCart("express", "FRESH20"),
                SuperAppDemoFreshWorkflows.freshOrderTrack(2),
                SuperAppDemoFreshWorkflows.freshOrderTrack(4),
                SuperAppDemoCommercePages.bitesHome(),
                SuperAppDemoCommercePages.bitesRestaurant(),
                SuperAppDemoCommerceWorkflows.bitesCart("BITES50"),
                SuperAppDemoCommerceWorkflows.bitesOrderTrack(2),
                SuperAppDemoCommercePages.martHome(),
                SuperAppDemoCommercePages.martProductDetail(),
                SuperAppDemoCommerceWorkflows.martCheckout("standard"),
                SuperAppDemoCommerceWorkflows.martOrderTrack(3),
                SuperAppDemoDiscoveryPages.pulseHome(),
                SuperAppDemoDiscoveryPages.pulseEventDetail(),
                SuperAppDemoDiscoveryWorkflows.pulseCheckout("arena_gold"),
                SuperAppDemoDiscoveryWorkflows.pulseTicketPass(),
                SuperAppDemoDiscoveryPages.sparkDeck(),
                SuperAppDemoDiscoveryPages.sparkMatches(),
                SuperAppDemoDiscoveryWorkflows.sparkChat(),
                SuperAppDemoDiscoveryWorkflows.sparkPreferences(),
                SuperAppDemoDiscoveryPages.tradeHome(),
                SuperAppDemoDiscoveryPages.tradeSupplier(),
                SuperAppDemoDiscoveryWorkflows.tradeQuotes(),
                SuperAppDemoDiscoveryWorkflows.tradePoTrack(2),
                SuperAppDemoPayPages.payHome(),
                SuperAppDemoPayPages.payTransfer("100"),
                SuperAppDemoPayPages.payCards(),
                SuperAppDemoPayPages.payReceipt(2),
                SuperAppDemoDiscoveryPages.watchStatus(),
            )
        for (page in pages) {
            assertTrue(page.snippets.isNotEmpty(), "Expected snippets for ${page.pageId}")
            for (snippet in page.snippets) {
                val renderer = assertNotNull(registry.resolve(snippet.snippetType), "Unknown ${snippet.snippetType}")
                val decoded = renderer.decode(snippet.data)
                assertTrue(decoded is AppResult.Success, "Decode failed for ${page.pageId}/${snippet.snippetId}")
            }
        }
        assertEquals(2, SuperAppDemoNudgeBuilders.nextStage(1))
        assertEquals(3, SuperAppDemoNudgeBuilders.nextStage(2))
        assertEquals(4, SuperAppDemoNudgeBuilders.nextStage(3))
        assertEquals(1, SuperAppDemoNudgeBuilders.nextStage(4))
    }

    @Test
    fun `upgraded super app workflows embed extended atom composed blocks`() {
        val upgradedPages =
            listOf(
                SuperAppDemoFreshWorkflows.freshItemDetail(),
                SuperAppDemoFreshWorkflows.freshCart("express", "FRESH20"),
                SuperAppDemoCommerceWorkflows.bitesCart("BITES50"),
                SuperAppDemoCommercePages.martProductDetail(),
                SuperAppDemoDiscoveryWorkflows.pulseTicketPass(),
                SuperAppDemoDiscoveryWorkflows.tradeQuotes(),
                SuperAppDemoPayPages.payHome(),
                SuperAppDemoPayPages.payTransfer("100"),
                SuperAppDemoPayPages.payReceipt(2),
            )
        val allSnippetIds = upgradedPages.flatMap { it.snippets }.map { it.snippetId }.toSet()
        val expectedExtendedBlocks =
            listOf(
                "fresh_price_rating_composed",
                "fresh_cart_slot_bill_block",
                "bites_bill_seal_composed",
                "mart_detail_pricing_composed",
                "pulse_qr_pass_block",
                "trade_quotes_telemetry_block",
                "pay_telemetry_row_block",
                "pay_receive_qr_block",
                "pay_rail_pin_composed",
                "pay_receipt_breakdown_block",
            )
        for (blockId in expectedExtendedBlocks) {
            assertTrue(blockId in allSnippetIds, "Missing extended composed_block snippet $blockId")
        }
    }

    @Test
    fun `snippet gallery samples cover all 23 canonical snippet types`() {
        val registry = BuiltInSnippetModule.createDefaultRegistry()
        val samples = SnippetsSamples.allItems()
        val sampleTypes = samples.map { it.envelope.snippetType }.toSet()
        val expectedTypes =
            setOf(
                SnippetTypes.HEADER,
                SnippetTypes.BANNER,
                SnippetTypes.METRIC_CARD,
                SnippetTypes.CARD,
                SnippetTypes.ACTION_ROW,
                SnippetTypes.FORM,
                SnippetTypes.EMPTY_STATE,
                SnippetTypes.DIVIDER,
                SnippetTypes.SPACER,
                SnippetTypes.CAROUSEL,
                SnippetTypes.GRID,
                SnippetTypes.TABS,
                SnippetTypes.ACCORDION,
                SnippetTypes.PRODUCT_CARD,
                SnippetTypes.SEARCH_BAR,
                SnippetTypes.CHIP_GROUP,
                SnippetTypes.SWIPE_DECK,
                SnippetTypes.NUDGE_BAR,
                SnippetTypes.MARQUEE_STRIP,
                SnippetTypes.ORDER_TRACKER,
                SnippetTypes.COMPOSED_BLOCK,
                SnippetTypes.CUSTOM_SLOT,
                SnippetTypes.GRAPH_CANVAS,
            )

        assertEquals(expectedTypes.size, samples.size)
        assertEquals(expectedTypes, sampleTypes)
        assertEquals(expectedTypes, registry.registeredTypes())

        for (sample in samples) {
            val renderer = assertNotNull(registry.resolve(sample.envelope.snippetType))
            val decoded = renderer.decode(sample.envelope.data)
            assertTrue(decoded is AppResult.Success, "Failed to decode ${sample.envelope.snippetType}")
        }
    }

    @Test
    fun `snippet crafter presets mold valid composed block wire contracts`() {
        val registry = BuiltInSnippetModule.createDefaultRegistry()
        val composedRenderer = assertNotNull(registry.resolve(SnippetTypes.COMPOSED_BLOCK))
        for (preset in CrafterPreset.entries) {
            for (root in CrafterRootContainer.entries) {
                val config = SnippetCrafterPresets.defaultConfigFor(preset).copy(rootContainer = root)
                val envelope = SnippetCrafterPresets.buildMoldedEnvelope(config = config, stepperQty = 2)
                assertEquals(SnippetTypes.COMPOSED_BLOCK, envelope.snippetType)
                assertTrue(composedRenderer.decode(envelope.data) is AppResult.Success)
                val json = SnippetCrafterPresets.formatEnvelopeJson(envelope)
                assertTrue(json.contains(preset.recipeName))
                if (preset == CrafterPreset.EXPRESS_PRODUCT_TILE) {
                    assertTrue(json.contains("box_alignment"))
                }
            }
        }
    }

    @Test
    fun `fresh home showcases sticky search media pager express molecules variant sheet and delivery card`() {
        val page = SuperAppDemoCommercePages.freshHome()
        val search = page.snippets.first { it.snippetId == "fresh_search_bar" }
        assertTrue(search.sticky, "Expected sticky=true on fresh_search_bar")

        val heroBlock =
            SduiJson.decodeFromJsonElement(
                ComposedBlockSnippetData.serializer(),
                page.snippets.first { it.snippetId == "fresh_hero_media_block" }.data,
            )
        val heroPager = flattenComposedNodes(heroBlock.root).firstOrNull { it.kind == ComposedNodeKind.MEDIA_PAGER }
        assertNotNull(heroPager)
        assertEquals(3, heroPager.mediaPager?.items?.size)

        val tilesBlock =
            SduiJson.decodeFromJsonElement(
                ComposedBlockSnippetData.serializer(),
                page.snippets.first { it.snippetId == "fresh_express_tiles_block" }.data,
            )
        val tileNodes = flattenComposedNodes(tilesBlock.root)
        val alignments = tileNodes.mapNotNull { it.boxAlignment }.toSet()
        assertTrue("top_start" in alignments)
        assertTrue("top_end" in alignments)
        assertTrue("bottom_start" in alignments)
        assertTrue(tileNodes.any { it.tracking != null && it.clickTracking != null })

        val variantChip =
            assertNotNull(tileNodes.firstOrNull { it.chip?.label == "500g ▼" }?.chip)
        val openAction = assertNotNull(variantChip.onClick)
        val dialogPayload = SduiJson.decodeFromJsonElement(OpenDialogPayload.serializer(), openAction.payload)
        assertEquals(OverlayPresentation.BOTTOM_SHEET, dialogPayload.presentation)
        assertTrue(dialogPayload.snippets.isNotEmpty(), "Expected rich snippets in variant picker sheet")

        val upsellBlock =
            SduiJson.decodeFromJsonElement(
                ComposedBlockSnippetData.serializer(),
                page.snippets.first { it.snippetId == "fresh_upsell_rail" }.data,
            )
        assertTrue(flattenComposedNodes(upsellBlock.root).any { it.kind == ComposedNodeKind.SCROLL_ROW })

        val deliveryBlock =
            SduiJson.decodeFromJsonElement(
                ComposedBlockSnippetData.serializer(),
                page.snippets.first { it.snippetId == "fresh_delivery_instructions" }.data,
            )
        val deliveryKinds = flattenComposedNodes(deliveryBlock.root).map { it.kind }.toSet()
        assertTrue(ComposedNodeKind.SWITCH in deliveryKinds)
        assertTrue(ComposedNodeKind.TEXT_FIELD in deliveryKinds)
        assertTrue(ComposedNodeKind.CHIP in deliveryKinds)
    }

    private fun flattenComposedNodes(node: ComposedNode): List<ComposedNode> {
        val descendants = node.children.flatMap(::flattenComposedNodes)
        return listOf(node) + descendants
    }

    @Test
    fun `storybook presets and wire contracts stay valid for live rendering`() {
        for (preset in ThemePreset.entries) {
            val light = resolveColorTokens(preset = preset, darkTheme = false)
            assertTrue(ColorAccessibility.meetsWcagAA(light.text.primary, light.surface.primary))
        }
        val sampleJson =
            SduiJson.encodeToString(
                ButtonAtom.serializer(),
                ButtonAtom(label = "Storybook", variant = ButtonVariant.PRIMARY),
            )
        assertTrue(sampleJson.contains("Storybook"))
    }
}
