package app.gameport.core.patch.patches

import app.gameport.core.patch.ApkPatch
import app.gameport.core.patch.PatchAssets
import app.gameport.core.patch.PatchContext
import app.gameport.core.patch.PatchSession
import app.gameport.core.patch.json.ATTR_NAME
import app.gameport.core.patch.json.ATTR_REQUIRED
import app.gameport.core.patch.json.ATTR_VALUE
import app.gameport.core.patch.json.ManifestAttr
import app.gameport.core.patch.json.element
import app.gameport.core.patch.json.elem
import app.gameport.core.patch.json.elemEach
import app.gameport.core.patch.json.nameAttribute
import app.gameport.core.patch.json.named
import app.gameport.core.patch.json.takeEach
import app.gameport.core.patch.json.takeNodes
import app.gameport.core.patch.json.takeNodesEach
import com.reandroid.json.JSONArray
import com.reandroid.json.JSONObject

/**
 * Forces OpenGL ES 3 on Quest 1 by modifying the Android manifest to:
 * 1. Declare requirement for OpenGL ES 3.0 (android:glEsVersion="0x00030000")
 * 2. Explicitly mark Vulkan as NOT required
 * This signals to the OpenXR runtime (Meta's) that the app should use OpenGL ES,
 * preventing xrCreateVulkanDeviceKHR validation failures on Quest 1's Adreno 540.
 */
object ForceGlesManifestPatch : ApkPatch {
    override val id = "force_gles_manifest"
    override val recommended = true
    override val locked = false

    /** Quest 1's codename and model identifiers. */
    private const val QUEST_1_CODENAME = "monterey"
    private const val QUEST_1_MODEL = "Quest"

    /** OpenGL ES 3.0 version code (0x00030000 = 196608). */
    private const val GLES_VERSION_3_0 = 196608

    /** The feature name for Vulkan. */
    private const val VULKAN_FEATURE = "android.hardware.vulkan.version"

    /** The feature name for OpenGL ES version. */
    private const val GLES_VERSION_FEATURE = "android.software.opengles.version"

    /** Application metadata key marking our declaration. */
    private const val META_KEY = "app.gameport.force_gles_manifest"

    /** Returns true when the device is a Quest 1 (original Quest). */
    internal fun isQuest1(context: PatchContext): Boolean {
        val codename = context.deviceCodename?.lowercase() ?: ""
        val model = context.deviceModel?.lowercase() ?: ""
        return codename == QUEST_1_CODENAME || model == QUEST_1_MODEL.lowercase() || model.startsWith("quest 1")
    }

    override fun apply(session: PatchSession, context: PatchContext, assets: PatchAssets) {
        if (!isQuest1(context)) return
        if (context.isVr == false) return

        patchManifest(session.manifest, context)
    }

    internal fun patchManifest(manifest: JSONObject, context: PatchContext) {
        manifest.takeNodesEach({ named("manifest") }) {
            // Handle uses-feature entries at manifest level
            val features = elem<JSONArray>("nodes").elemEach<JSONObject> { named("uses-feature") }

            // Check if game already declares these features (we don't override game's own declarations)
            val hasGameGles = features.any { it.nameAttribute() == GLES_VERSION_FEATURE }
            val hasGameVulkan = features.any { it.nameAttribute() == VULKAN_FEATURE }

            takeNodes {
                val nodes = this ?: JSONArray()

                // Add our OpenGL ES 3.0 requirement if game doesn't have its own
                if (!hasGameGles) {
                    nodes.put(
                        element(
                            "uses-feature",
                            ManifestAttr("name", ATTR_NAME, "STRING", GLES_VERSION_FEATURE),
                            ManifestAttr("glEsVersion", ATTR_VALUE, "INT", GLES_VERSION_3_0),
                            ManifestAttr("required", ATTR_REQUIRED, "BOOLEAN", true),
                        ),
                    )
                }

                // Add our Vulkan not-required declaration if game doesn't have its own
                if (!hasGameVulkan) {
                    nodes.put(
                        element(
                            "uses-feature",
                            ManifestAttr("name", ATTR_NAME, "STRING", VULKAN_FEATURE),
                            ManifestAttr("required", ATTR_REQUIRED, "BOOLEAN", false),
                        ),
                    )
                }

                nodes
            }

            // Mark our changes in application meta-data (so we can identify our entries on repatch)
            takeNodesEach({ named("application") }) {
                takeNodes {
                    val nodes = this ?: JSONArray()
                    nodes.takeEach<JSONObject>({ named("meta-data") && nameAttribute() == META_KEY }) { null }
                    nodes.put(
                        element(
                            "meta-data",
                            ManifestAttr("name", ATTR_NAME, "STRING", META_KEY),
                            ManifestAttr("value", ATTR_VALUE, "STRING", "1"),
                        ),
                    )
                    nodes
                }
            }
        }
    }
}