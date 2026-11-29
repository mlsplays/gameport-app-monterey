package app.gameport.core.patch.patches

import app.gameport.core.patch.ApkPatch
import app.gameport.core.patch.PatchAssets
import app.gameport.core.patch.PatchContext
import app.gameport.core.patch.PatchSession
import app.gameport.core.patch.json.ATTR_NAME
import app.gameport.core.patch.json.ATTR_VALUE
import app.gameport.core.patch.json.ManifestAttr
import app.gameport.core.patch.json.element
import app.gameport.core.patch.json.elem
import app.gameport.core.patch.json.elemEach
import app.gameport.core.patch.json.named
import app.gameport.core.patch.json.nameAttribute
import app.gameport.core.patch.json.takeEach
import app.gameport.core.patch.json.takeNodes
import app.gameport.core.patch.json.takeNodesEach
import com.reandroid.json.JSONArray
import com.reandroid.json.JSONObject

/**
 * Tells a Meta Quest which headsets the game is made for, in the application metadata `com.oculus.supportedDevices`. A game that does not list the headset it runs on is
 * started in compatibility mode, as if on an older Quest: the runtime then offers it only the frame rates of that one, so a request for 90 or 120 Hz is refused
 * ("display refresh rate unsupported") whatever the screen can do. A game that lists the Quest 3 is taken for one made for it.
 *
 * Only on a Meta headset, only for a VR game, only when the player chose a frame rate for it ([PatchContext.metaHighRefresh]): a game left as it is keeps its own manifest, since
 * leaving compatibility mode changes more than the frame rates. And only when the game says nothing about it: a list the game came with is never replaced.
 * GamePort leaves a mark ([MARK]) when it adds the list, so it can be told apart from the game's own and taken away by patching the game again.
 *
 * Quest 1 (codename "monterey", model "Quest") only supports 72 Hz and its VrDriver does not recognize "quest3" or "quest3s" as valid device types.
 * Declaring support for them causes a crash ("Unknown device type: quest 3"). This patch excludes Quest 1 from the Quest 3/3S entries.
 */
object MetaSupportedDevicesPatch : ApkPatch {
    override val id = "meta_supported_devices"
    override val recommended = true
    override val locked = false

    /** The headset family this patch is for (`meta`, see [app.gameport.core.model.vr.MetaQuestPlatform]). */
    const val FAMILY = "meta"

    const val NAME = "com.oculus.supportedDevices"

    /** The metadata GamePort adds beside the list, to tell that the list is its own. */
    const val MARK = "app.gameport.supported_devices"

    /** The current Quests (Quest 2 and newer), as Meta names them for this entry. */
    const val VALUE = "quest2|questpro|quest3|quest3s"

    /** Quest 1's codename and model identifiers. */
    private const val QUEST_1_CODENAME = "monterey"
    private const val QUEST_1_MODEL = "Quest"

    /** The Quest 1 only supports 72 Hz; it gets no Quest 3/3S entries. */
    private const val VALUE_QUEST_1 = "quest2|questpro"

    /** Returns true when the device is a Quest 1 (original Quest), which cannot handle quest3/quest3s in supportedDevices. */
    private fun isQuest1(context: PatchContext): Boolean {
        val codename = context.deviceCodename?.lowercase() ?: ""
        val model = context.deviceModel?.lowercase() ?: ""
        return codename == QUEST_1_CODENAME || model == QUEST_1_MODEL.lowercase() || model.startsWith("quest 1")
    }

    /** The supportedDevices value appropriate for this device. */
    private fun supportedDevicesValue(context: PatchContext): String = if (isQuest1(context)) VALUE_QUEST_1 else VALUE

    /** Whether this patch should run for the given context.
     * On Quest 1: always run to strip quest3/quest3s (they cause a hard crash).
     * On other Meta headsets: only run when the player chose a custom refresh rate (metaHighRefresh). */
    internal fun wanted(context: PatchContext): Boolean {
        if (context.isVr != false && context.deviceFamily == FAMILY) {
            return if (isQuest1(context)) true else context.metaHighRefresh
        }
        return false
    }

    override fun apply(session: PatchSession, context: PatchContext, assets: PatchAssets) {
        if (wanted(context)) patchManifest(session.manifest, context)
        // The player turned the choice off: a game patched again keeps what an earlier patch gave it, so the declaration GamePort added (it left its mark) is taken away.
        else if (context.deviceFamily == FAMILY) removeOwn(session.manifest)
    }

    /** Takes away the declaration and the mark when the mark is there: a list the game came with has no mark, and is left alone. */
    internal fun removeOwn(manifest: JSONObject) {
        manifest.takeNodesEach({ named("manifest") }) {
            takeNodesEach({ named("application") }) {
                takeNodes {
                    val ours = this?.elemEach<JSONObject> { named("meta-data") }?.any { it.nameAttribute() == MARK } == true
                    if (ours) takeEach<JSONObject>({ named("meta-data") && (nameAttribute() == NAME || nameAttribute() == MARK) }) { null }
                    this
                }
            }
        }
    }

    internal fun patchManifest(manifest: JSONObject, context: PatchContext) {
        manifest.takeNodesEach({ named("manifest") }) {
            takeNodesEach({ named("application") }) {
                takeNodes {
                    val nodes = this ?: JSONArray()
                    val metaNodes = nodes.elemEach<JSONObject> { named("meta-data") }
                    val existing = metaNodes.firstOrNull { it.nameAttribute() == NAME }
                    val value = supportedDevicesValue(context)
                    if (existing != null) {
                        val currentValue = existing.elem<JSONArray>("attributes")
                            ?.elemEach<JSONObject> { named("value") }
                            ?.firstOrNull()
                            ?.opt("data")?.toString() ?: ""
                        // On Quest 1, replace any value that contains quest3/quest3s with the safe value
                        if (isQuest1(context) && (currentValue.contains("quest3") || currentValue.contains("quest3s"))) {
                            existing.elem<JSONArray>("attributes")
                                ?.elemEach<JSONObject> { named("value") }
                                ?.firstOrNull()
                                ?.put("data", value)
                            // Ensure our mark is present
                            val markNode = metaNodes.firstOrNull { it.nameAttribute() == MARK }
                            if (markNode == null) {
                                nodes.put(element("meta-data", ManifestAttr("name", ATTR_NAME, "STRING", MARK), ManifestAttr("value", ATTR_VALUE, "STRING", "1")))
                            }
                        }
                        // If not Quest 1, or value doesn't contain quest3/quest3s, leave as-is (game's own list)
                    } else {
                        // No existing entry: add our value and mark
                        nodes.put(element("meta-data", ManifestAttr("name", ATTR_NAME, "STRING", NAME), ManifestAttr("value", ATTR_VALUE, "STRING", value)))
                        nodes.put(element("meta-data", ManifestAttr("name", ATTR_NAME, "STRING", MARK), ManifestAttr("value", ATTR_VALUE, "STRING", "1")))
                    }
                    nodes
                }
            }
        }
    }
}
