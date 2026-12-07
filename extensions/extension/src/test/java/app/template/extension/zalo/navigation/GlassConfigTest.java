package app.template.extension.zalo.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import app.template.extension.zalo.navigation.LiquidGlassNav.GlassConfig;

public class GlassConfigTest {
    @Test
    public void defaultsReproduceTheShippedLook() {
        GlassConfig config = GlassConfig.defaults();
        assertEquals(8, config.blurDp);
        assertEquals(24, config.refractDp);
        assertEquals(0x48, config.tintAlpha(true));
        assertEquals(0x60, config.tintAlpha(false));
        assertEquals(0.5f, config.dispersionValue(), 0f);
        assertEquals(18, config.bevelDp);
        assertEquals(1.5f, config.falloffValue(), 1e-6f);
        assertEquals(1.0f, config.specularValue(), 1e-6f);
        assertEquals(160, config.saturation);
        assertTrue(config.linked && config.drop && config.drag && config.press);
        assertEquals(-1, config.preset());
    }

    @Test
    public void opticalLinkageUpdatesCoupledAttributesWhenEnabled() {
        GlassConfig config = GlassConfig.defaults();
        config.refractDp = 0;
        config.linkFrom(GlassConfig.OpticalControl.REFRACT, false);
        assertEquals(6, config.bevelDp);
        assertEquals(0, config.dispersion);
        assertEquals(40, config.specular);
        assertEquals(90, config.falloffPct);

        config.linked = false;
        config.refractDp = 24;
        config.linkFrom(GlassConfig.OpticalControl.REFRACT, false);
        assertEquals("unlinked config must leave sibling optics unchanged", 6, config.bevelDp);
        assertEquals(0, config.dispersion);
    }

    @Test
    public void tintPercentMapsToRoundedAlpha() {
        GlassConfig config = GlassConfig.defaults();
        config.tintLight = 65;
        config.tintDark = 0;
        assertEquals(166, config.tintAlpha(false));
        assertEquals(0, config.tintAlpha(true));
        config.tintDark = 80;
        assertEquals(204, config.tintAlpha(true));
    }

    @Test
    public void presetsMatchOnlyOnAllLookValues() {
        GlassConfig config = GlassConfig.defaults();
        config.applyPreset(GlassConfig.PRESET_FROSTED);
        assertEquals(GlassConfig.PRESET_FROSTED, config.preset());
        config.drop = false;
        assertEquals("switches are not part of a style", GlassConfig.PRESET_FROSTED, config.preset());
        config.dispersion = 16;
        assertEquals(-1, config.preset());
        config.applyPreset(GlassConfig.PRESET_CLEAR);
        assertEquals(GlassConfig.PRESET_CLEAR, config.preset());
        assertEquals(0.3f, config.dispersionValue(), 1e-6f);
    }
}
