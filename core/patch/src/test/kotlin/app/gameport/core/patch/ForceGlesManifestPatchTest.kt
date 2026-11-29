package app.gameport.core.patch

import app.gameport.core.patch.json.ATTR_NAME
import app.gameport.core.patch.json.ATTR_REQUIRED
import app.gameport.core.patch.json.ATTR_VALUE
import app.gameport.core.patch.json.ManifestAttr
import app.gameport.core.patch.json.element
import app.gameport.core.patch.json.elem
import app.gameport.core.patch.json.elemEach
import app.gameport.core.patch.json.named
import app.gameport.core.patch.json.nameAttribute
import app.gameport.core.patch.patches.ForceGlesManifestPatch
import com.reandroid.json.JSONArray
import com.reandroid.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForceGlesManifestPatchTest {

    private fun context(isVr: Boolean?, family: String?, chosen: Boolean = true, deviceModel: String? = null, deviceCodename: String? = null) =
        PatchContext(steamAppId = 1, steamId = 2, personaName = "test", isVr = isVr, deviceFamily = family, metaHighRefresh = chosen, deviceModel = deviceModel, deviceCodename = deviceCodename)

    private fun manifest(vararg existing: JSONObject): JSONObject {
        // existing can be uses-feature (at manifest level) or meta-data (at application level)
        val manifestChildren = mutableListOf<JSONObject>()
        val appChildren = mutableListOf<JSONObject>()
        for (e in existing) {
            // Check the node name via the "name" field in the JSON
            val nodeName = e.opt("name")?.toString() ?: ""
            if (nodeName == "uses-feature") manifestChildren.add(e)
            else appChildren.add(e)
        }
        val application = element("application", children = appChildren)
        manifestChildren.add(application)
        return JSONObject().put("node_type", "element").put("name", "manifest").put(
            "nodes", JSONArray(manifestChildren)
        ).let { JSONObject().put("nodes", JSONArray().put(it)) }
    }

    private fun usesFeature(name: String, required: Boolean = true, glEsVersion: Int? = null): JSONObject {
        val attrs = mutableListOf<ManifestAttr>(
            ManifestAttr("name", ATTR_NAME, "STRING", name),
            ManifestAttr("required", ATTR_REQUIRED, "BOOLEAN", required),
        )
        if (glEsVersion != null) {
            attrs.add(ManifestAttr("glEsVersion", ATTR_VALUE, "INT", glEsVersion))
        }
        return element("uses-feature", *attrs.toTypedArray())
    }

    private fun metaData(name: String, value: String): JSONObject =
        element("meta-data", ManifestAttr("name", ATTR_NAME, "STRING", name), ManifestAttr("value", ATTR_VALUE, "STRING", value))

    private fun getFeatures(root: JSONObject): List<Pair<String, Boolean>> {
        return root.elem<JSONArray>("nodes").elemEach<JSONObject> { named("manifest") }.single()
            .elem<JSONArray>("nodes").elemEach<JSONObject> { named("uses-feature") }.map { node ->
                (node.nameAttribute() ?: "") to (node.elem<JSONArray>("attributes").elemEach<JSONObject> { named("required") }.firstOrNull()?.opt("data")?.toString() == "true")
            }
    }

    private fun getMetaData(root: JSONObject): List<Pair<String, String>> {
        return root.elem<JSONArray>("nodes").elemEach<JSONObject> { named("manifest") }.single()
            .elem<JSONArray>("nodes").elemEach<JSONObject> { named("application") }.single()
            .elem<JSONArray>("nodes").elemEach<JSONObject> { named("meta-data") }.map { node ->
                (node.nameAttribute() ?: "") to (node.elem<JSONArray>("attributes").elemEach<JSONObject> { named("value") }.firstOrNull()?.opt("data")?.toString() ?: "")
            }
    }

    @Test
    fun `Quest 1 (monterey codename) triggers the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        assertTrue(ForceGlesManifestPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 1 (Quest model) triggers the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceModel = "Quest")
        assertTrue(ForceGlesManifestPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 2 (hollywood codename) does not trigger the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "hollywood")
        assertFalse(ForceGlesManifestPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 3 (eureka codename) does not trigger the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "eureka")
        assertFalse(ForceGlesManifestPatch.isQuest1(ctx))
    }

    @Test
    fun `isQuest1 detects Quest 1 regardless of VR mode (apply checks isVr)`() {
        // isQuest1 is just a device detector; apply() separately checks context.isVr
        val vrCtx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val flatCtx = context(isVr = false, family = "meta", deviceCodename = "monterey")
        assertTrue(ForceGlesManifestPatch.isQuest1(vrCtx))
        assertTrue(ForceGlesManifestPatch.isQuest1(flatCtx))
    }

    @Test
    fun `adds OpenGL ES 3 requirement and Vulkan not-required on Quest 1`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val root = manifest()
        ForceGlesManifestPatch.patchManifest(root, ctx)

        val features = getFeatures(root)
        assertTrue(features.any { it.first == "android.software.opengles.version" && it.second == true })
        assertTrue(features.any { it.first == "android.hardware.vulkan.version" && it.second == false })

        val meta = getMetaData(root)
        assertTrue(meta.any { it.first == "app.gameport.force_gles_manifest" && it.second == "1" })
    }

    @Test
    fun `does not override game OpenGL ES declaration`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val root = manifest(usesFeature("android.software.opengles.version", required = true, glEsVersion = 196608))
        ForceGlesManifestPatch.patchManifest(root, ctx)

        val features = getFeatures(root)
        // Should only have one GLES feature (the game's own)
        assertEquals(1, features.count { it.first == "android.software.opengles.version" })
        // But should still add Vulkan not-required
        assertTrue(features.any { it.first == "android.hardware.vulkan.version" && it.second == false })
    }

    @Test
    fun `does not override game own Vulkan declaration`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val root = manifest(usesFeature("android.hardware.vulkan.version", required = false))
        ForceGlesManifestPatch.patchManifest(root, ctx)

        val features = getFeatures(root)
        // Should only have one Vulkan feature (the game's own)
        assertEquals(1, features.count { it.first == "android.hardware.vulkan.version" })
        // But should still add GLES requirement
        assertTrue(features.any { it.first == "android.software.opengles.version" && it.second == true })
    }

    @Test
    fun `does not override game own Vulkan required declaration`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val root = manifest(usesFeature("android.hardware.vulkan.version", required = true))
        ForceGlesManifestPatch.patchManifest(root, ctx)

        val features = getFeatures(root)
        // Should keep game's required Vulkan
        assertEquals(1, features.count { it.first == "android.hardware.vulkan.version" })
        assertTrue(features.any { it.first == "android.hardware.vulkan.version" && it.second == true })
    }
}