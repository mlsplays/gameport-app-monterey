package app.gameport.core.patch

import app.gameport.core.patch.json.ATTR_NAME
import app.gameport.core.patch.json.ATTR_VALUE
import app.gameport.core.patch.json.ManifestAttr
import app.gameport.core.patch.json.element
import app.gameport.core.patch.json.elem
import app.gameport.core.patch.json.elemEach
import app.gameport.core.patch.json.named
import app.gameport.core.patch.json.nameAttribute
import app.gameport.core.patch.patches.MetaSupportedDevicesPatch
import com.reandroid.json.JSONArray
import com.reandroid.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetaSupportedDevicesPatchTest {
    private fun metaData(name: String, value: String) =
        element("meta-data", ManifestAttr("name", ATTR_NAME, "STRING", name), ManifestAttr("value", ATTR_VALUE, "STRING", value))

    private fun manifest(vararg existing: JSONObject): JSONObject =
        JSONObject().put("node_type", "element").put("name", "manifest").put(
            "nodes",
            JSONArray().put(element("application", children = existing.toList())),
        ).let { JSONObject().put("nodes", JSONArray().put(it)) }

    private fun metaOf(root: JSONObject): List<Pair<String?, String?>> {
        val application = root.elem<JSONArray>("nodes").elemEach<JSONObject> { named("manifest") }.single()
            .elem<JSONArray>("nodes").elemEach<JSONObject> { named("application") }.single()
        return application.elem<JSONArray>("nodes").elemEach<JSONObject> { named("meta-data") }.map { node ->
            node.nameAttribute() to node.elem<JSONArray>("attributes").elemEach<JSONObject> { named("value") }.firstOrNull()?.opt("data")?.toString()
        }.reversed()
    }

    private fun context(isVr: Boolean?, family: String?, chosen: Boolean = true, deviceModel: String? = null, deviceCodename: String? = null) =
        PatchContext(steamAppId = 1, steamId = 2, personaName = "test", isVr = isVr, deviceFamily = family, metaHighRefresh = chosen, deviceModel = deviceModel, deviceCodename = deviceCodename)

    @Test
    fun `a VR game patched on a Quest is told it is made for the current Quests`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "hollywood")
        assertTrue(MetaSupportedDevicesPatch.wanted(ctx))
        val root = manifest()
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro|quest3|quest3s", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `a list the game came with is never replaced`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "hollywood")
        val root = manifest(metaData("com.oculus.supportedDevices", "quest2"))
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2"), metaOf(root))
    }

    @Test
    fun `a game is left as it is when the player chose no frame rate (Quest 2+)`() {
        // On Quest 2+, the patch only runs when a custom refresh rate is chosen
        assertFalse(MetaSupportedDevicesPatch.wanted(context(isVr = true, family = "meta", chosen = false, deviceCodename = "hollywood")))
    }

    @Test
    fun `Quest 1 patch runs even when player chose no frame rate (to prevent crash)`() {
        // On Quest 1, the patch ALWAYS runs to strip quest3/quest3s which cause a hard crash
        assertTrue(MetaSupportedDevicesPatch.wanted(context(isVr = true, family = "meta", chosen = false, deviceCodename = "monterey")))
        val root = manifest(metaData("com.oculus.supportedDevices", "quest2|questpro|quest3|quest3s"))
        MetaSupportedDevicesPatch.patchManifest(root, context(isVr = true, family = "meta", chosen = false, deviceCodename = "monterey"))
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `nothing is wanted on another headset, off a headset, or for a flat game`() {
        assertFalse(MetaSupportedDevicesPatch.wanted(context(isVr = true, family = "pico")))
        assertFalse(MetaSupportedDevicesPatch.wanted(context(isVr = true, family = "openxr")))
        assertFalse(MetaSupportedDevicesPatch.wanted(context(isVr = true, family = null)))
        assertFalse(MetaSupportedDevicesPatch.wanted(context(isVr = false, family = "meta")))
    }

    @Test
    fun `turning the choice off takes away the declaration GamePort added, and only that one`() {
        val ours = manifest(metaData("com.oculus.supportedDevices", "quest2|questpro|quest3|quest3s"), metaData("app.gameport.supported_devices", "1"), metaData("other", "x"))
        MetaSupportedDevicesPatch.removeOwn(ours)
        assertEquals(listOf<Pair<String?, String?>>("other" to "x"), metaOf(ours))
        // The list the game came with has no mark: it stays.
        val theirs = manifest(metaData("com.oculus.supportedDevices", "quest2"))
        MetaSupportedDevicesPatch.removeOwn(theirs)
        assertEquals(listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2"), metaOf(theirs))
    }

    @Test
    fun `Quest 1 (monterey codename) gets only quest2 and questpro in supportedDevices`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        assertTrue(MetaSupportedDevicesPatch.wanted(ctx))
        val root = manifest()
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 1 (Quest model) gets only quest2 and questpro in supportedDevices`() {
        val ctx = context(isVr = true, family = "meta", deviceModel = "Quest")
        assertTrue(MetaSupportedDevicesPatch.wanted(ctx))
        val root = manifest()
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 2 (hollywood codename) gets full supportedDevices list`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "hollywood")
        assertTrue(MetaSupportedDevicesPatch.wanted(ctx))
        val root = manifest()
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro|quest3|quest3s", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 3 (eureka codename) gets full supportedDevices list`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "eureka")
        assertTrue(MetaSupportedDevicesPatch.wanted(ctx))
        val root = manifest()
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro|quest3|quest3s", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 3S (panama codename) gets full supportedDevices list`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "panama")
        assertTrue(MetaSupportedDevicesPatch.wanted(ctx))
        val root = manifest()
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro|quest3|quest3s", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest Pro (eureka codename) gets full supportedDevices list`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "eureka", deviceModel = "Quest Pro")
        assertTrue(MetaSupportedDevicesPatch.wanted(ctx))
        val root = manifest()
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro|quest3|quest3s", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 1 replaces existing quest3 or quest3s in supportedDevices with safe value`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val root = manifest(metaData("com.oculus.supportedDevices", "quest2|questpro|quest3|quest3s"))
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 1 replaces existing quest3 in supportedDevices with safe value`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val root = manifest(metaData("com.oculus.supportedDevices", "quest2|quest3"))
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 1 replaces existing quest3s in supportedDevices with safe value`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val root = manifest(metaData("com.oculus.supportedDevices", "quest2|questpro|quest3s"))
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(
            listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|questpro", "app.gameport.supported_devices" to "1"),
            metaOf(root),
        )
    }

    @Test
    fun `Quest 2 does not replace game's own supportedDevices list even with quest3`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "hollywood")
        val root = manifest(metaData("com.oculus.supportedDevices", "quest2|quest3"))
        MetaSupportedDevicesPatch.patchManifest(root, ctx)
        assertEquals(listOf<Pair<String?, String?>>("com.oculus.supportedDevices" to "quest2|quest3"), metaOf(root))
    }
}
