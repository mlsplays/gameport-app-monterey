package app.gameport.core.patch

import app.gameport.core.patch.patches.ForceGlesPatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForceGlesPatchTest {

    private fun context(isVr: Boolean?, family: String?, chosen: Boolean = true, deviceModel: String? = null, deviceCodename: String? = null) =
        PatchContext(steamAppId = 1, steamId = 2, personaName = "test", isVr = isVr, deviceFamily = family, metaHighRefresh = chosen, deviceModel = deviceModel, deviceCodename = deviceCodename)

    @Test
    fun `Quest 1 (monterey codename) triggers the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        // We can't directly test apply() without a full session, but we can test the logic
        assertTrue(ForceGlesPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 1 (Quest model) triggers the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceModel = "Quest")
        assertTrue(ForceGlesPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 1 (Quest 1 model) triggers the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceModel = "Quest 1")
        assertTrue(ForceGlesPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 2 (hollywood codename) does not trigger the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "hollywood")
        assertFalse(ForceGlesPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 3 (eureka codename) does not trigger the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "eureka")
        assertFalse(ForceGlesPatch.isQuest1(ctx))
    }

    @Test
    fun `Quest 3S (panama codename) does not trigger the patch`() {
        val ctx = context(isVr = true, family = "meta", deviceCodename = "panama")
        assertFalse(ForceGlesPatch.isQuest1(ctx))
    }

    @Test
    fun `isQuest1 detects Quest 1 regardless of VR mode (apply() checks isVr)`() {
        // isQuest1 is just a device detector; apply() separately checks context.isVr
        val vrCtx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val flatCtx = context(isVr = false, family = "meta", deviceCodename = "monterey")
        assertTrue(ForceGlesPatch.isQuest1(vrCtx))
        assertTrue(ForceGlesPatch.isQuest1(flatCtx))
    }

    @Test
    fun `isQuest1 detects Quest 1 regardless of device family (apply() checks family if needed)`() {
        // isQuest1 is just a device detector based on codename/model
        val metaCtx = context(isVr = true, family = "meta", deviceCodename = "monterey")
        val picoCtx = context(isVr = true, family = "pico", deviceCodename = "monterey")
        assertTrue(ForceGlesPatch.isQuest1(metaCtx))
        assertTrue(ForceGlesPatch.isQuest1(picoCtx))
    }

    @Test
    fun `modifyUnitySettings puts OpenGLES3 first and removes Vulkan`() {
        val input = """
            <settings>
              <gfxDeviceType>Vulkan</gfxDeviceType>
              <gfxDeviceType>OpenGLES3</gfxDeviceType>
            </settings>
        """.trimIndent()

        val output = ForceGlesPatch.modifyUnitySettings(input)

        // OpenGLES3 should be first
        val firstApi = output.substringAfter("<gfxDeviceType>").substringBefore("</gfxDeviceType>")
        assertEquals("OpenGLES3", firstApi)

        // Vulkan should be removed
        assertFalse(output.contains("<gfxDeviceType>Vulkan</gfxDeviceType>"))
    }

    @Test
    fun `modifyUnitySettings handles OpenGLES3 already first`() {
        val input = """
            <settings>
              <gfxDeviceType>OpenGLES3</gfxDeviceType>
              <gfxDeviceType>Vulkan</gfxDeviceType>
            </settings>
        """.trimIndent()

        val output = ForceGlesPatch.modifyUnitySettings(input)

        // Should remain unchanged (OpenGLES3 already first)
        assertEquals(input, output)
    }

    @Test
    fun `modifyUnitySettings handles only Vulkan present`() {
        val input = """
            <settings>
              <gfxDeviceType>Vulkan</gfxDeviceType>
            </settings>
        """.trimIndent()

        val output = ForceGlesPatch.modifyUnitySettings(input)

        // OpenGLES3 should be added, Vulkan removed
        assertTrue(output.contains("<gfxDeviceType>OpenGLES3</gfxDeviceType>"))
        assertFalse(output.contains("<gfxDeviceType>Vulkan</gfxDeviceType>"))
    }

    @Test
    fun `modifyUnitySettings handles only OpenGLES3 present`() {
        val input = """
            <settings>
              <gfxDeviceType>OpenGLES3</gfxDeviceType>
            </settings>
        """.trimIndent()

        val output = ForceGlesPatch.modifyUnitySettings(input)

        // Should remain unchanged
        assertEquals(input, output)
    }

    @Test
    fun `modifyUnitySettings handles other APIs`() {
        val input = """
            <settings>
              <gfxDeviceType>Vulkan</gfxDeviceType>
              <gfxDeviceType>OpenGLES3</gfxDeviceType>
              <gfxDeviceType>Metal</gfxDeviceType>
            </settings>
        """.trimIndent()

        val output = ForceGlesPatch.modifyUnitySettings(input)

        // OpenGLES3 first, Vulkan removed, Metal preserved
        val gfxDeviceTypes = """<gfxDeviceType>([^<]+)</gfxDeviceType>""".toRegex()
        val apis = gfxDeviceTypes.findAll(output).map { it.groupValues[1] }.toList()

        assertEquals(listOf("OpenGLES3", "Metal"), apis)
    }
}