package app.gameport.core.patch.patches

import app.gameport.core.patch.ApkPatch
import app.gameport.core.patch.PatchAssets
import app.gameport.core.patch.PatchContext
import app.gameport.core.patch.PatchSession
import app.gameport.core.patch.json.element
import app.gameport.core.patch.json.elem
import app.gameport.core.patch.json.elemEach
import app.gameport.core.patch.json.named
import app.gameport.core.patch.json.takeEach
import app.gameport.core.patch.json.takeNodes
import app.gameport.core.patch.json.takeNodesEach
import com.reandroid.json.JSONArray
import com.reandroid.json.JSONObject

/**
 * Forces OpenGL ES 3 on Quest 1 by patching Unity's graphics API settings.
 * Quest 1's Adreno 540 cannot support the Vulkan features that Unity's OpenXR loader (via OVRPlugin/ngfx_rs) tries to use.
 * This patch modifies the Unity PlayerSettings in the APK to prefer OpenGLES3 over Vulkan.
 */
object ForceGlesPatch : ApkPatch {
    override val id = "force_gles"
    override val recommended = true
    override val locked = false

    /** Quest 1's codename and model identifiers. */
    private const val QUEST_1_CODENAME = "monterey"
    private const val QUEST_1_MODEL = "Quest"

    /** Returns true when the device is a Quest 1 (original Quest). */
    internal fun isQuest1(context: PatchContext): Boolean {
        val codename = context.deviceCodename?.lowercase() ?: ""
        val model = context.deviceModel?.lowercase() ?: ""
        return codename == QUEST_1_CODENAME || model == QUEST_1_MODEL.lowercase() || model.startsWith("quest 1")
    }

    override fun apply(session: PatchSession, context: PatchContext, assets: PatchAssets) {
        if (!isQuest1(context)) return
        if (context.isVr == false) return

        // Unity stores graphics API preference in assets/bin/Data/settings.xml
        // We need to ensure OpenGLES3 is first (or only) in the list
        val settingsPath = "assets/bin/Data/settings.xml"
        val settingsContent = session.readFile(settingsPath)?.let { String(it) } ?: return

        // Parse and modify the settings.xml to force OpenGLES3
        val modified = modifyUnitySettings(settingsContent)
        if (modified != settingsContent) {
            session.addFile(settingsPath, modified.toByteArray())
        }
    }

    /**
     * Modifies Unity's settings.xml to force OpenGLES3 as the only graphics API.
     * Unity's settings.xml contains <gfxDeviceType> entries for each graphics API in order of preference.
     */
    internal fun modifyUnitySettings(xml: String): String {
        // Unity settings.xml format (simplified):
        // <settings>
        //   <gfxDeviceType>Vulkan</gfxDeviceType>
        //   <gfxDeviceType>OpenGLES3</gfxDeviceType>
        // </settings>
        //
        // We want to make OpenGLES3 the first (and ideally only) entry

        // Find all gfxDeviceType entries
        val gfxDeviceTypes = """<gfxDeviceType>([^<]+)</gfxDeviceType>""".toRegex()
        val matches = gfxDeviceTypes.findAll(xml).map { it.groupValues[1] }.toList()

        if (matches.isEmpty()) return xml

        // Check if OpenGLES3 is already first
        if (matches.first().equals("OpenGLES3", ignoreCase = true)) return xml

        // Reorder: put OpenGLES3 first, remove Vulkan if present
        val reordered = mutableListOf<String>()
        var hasOpenGLES3 = false

        for (api in matches) {
            if (api.equals("OpenGLES3", ignoreCase = true)) {
                hasOpenGLES3 = true
                reordered.add(0, api) // Add to front
            } else if (!api.equals("Vulkan", ignoreCase = true)) {
                reordered.add(api)
            }
            // Skip Vulkan entirely on Quest 1
        }

        if (!hasOpenGLES3) {
            reordered.add(0, "OpenGLES3")
        }

        // Rebuild the XML with reordered gfxDeviceType entries
        // Replace only the first reordered.size matches; remove any remaining
        var idx = 0
        var result = gfxDeviceTypes.replace(xml) { match ->
            if (idx < reordered.size) {
                val replacement = reordered[idx++]
                "<gfxDeviceType>$replacement</gfxDeviceType>"
            } else {
                // Remove extra entries beyond what we want to keep
                ""
            }
        }

        return result
    }
}