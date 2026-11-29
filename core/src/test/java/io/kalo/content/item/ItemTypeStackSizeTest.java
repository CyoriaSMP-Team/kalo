package io.kalo.content.item;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A tool with no stack size in its YAML must not get the plain-item default of 64: Bedrock rejects an
 * item that is both damageable and stackable and silently shows the vanilla item instead.
 *
 * <p>Only the rule is tested here; reading the YAML needs the server's registry, which unit tests
 * do not have.</p>
 */
class ItemTypeStackSizeTest {

    @Test
    void aDamageableBaseItemDefaultsToOne() {
        assertEquals(1, ItemType.defaultStackSize(Material.NETHERITE_AXE));
        assertEquals(1, ItemType.defaultStackSize(Material.BOW));
        assertEquals(1, ItemType.defaultStackSize(Material.NETHERITE_HELMET));
        assertEquals(1, ItemType.defaultStackSize(Material.SHIELD));
    }

    @Test
    void aPlainBaseItemKeepsTheUsualDefault() {
        assertEquals(64, ItemType.defaultStackSize(Material.PAPER));
    }

    @Test
    void aPotionBaseItemIsUnchanged() {
        // Not damageable, so cosmetics built on it keep stacking as before.
        assertEquals(64, ItemType.defaultStackSize(Material.POTION));
    }
}
