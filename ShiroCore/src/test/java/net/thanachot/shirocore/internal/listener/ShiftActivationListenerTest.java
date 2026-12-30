package net.thanachot.shirocore.internal.listener;

import net.thanachot.shirocore.internal.ability.StandardAbilityManager;
import net.thanachot.shirocore.internal.system.ShiftActivationManager;
import net.thanachot.shiroverse.api.ability.ShiftAbility;
import net.thanachot.shiroverse.api.event.ShiftActivationEvent;
import net.thanachot.shiroverse.api.event.ShiftProgressEvent;
import net.thanachot.shiroverse.api.handler.ShiftActivationHandler;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShiftActivationListenerTest {
    private final ShiftActivationManager legacy = new ShiftActivationManager();
    private final StandardAbilityManager abilities = new StandardAbilityManager();
    private final ShiftActivationListener listener = new ShiftActivationListener(legacy, abilities);
    private final Player player = mock(Player.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);
    private final PluginManager plugins = mock(PluginManager.class);
    private final ItemStack air = item(Material.AIR);
    private final ItemStack stick = item(Material.STICK);

    private static ItemStack item(Material material) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(material);
        return item;
    }

    private void hands(ItemStack main, ItemStack off) {
        when(player.getInventory()).thenReturn(inventory);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(inventory.getItemInMainHand()).thenReturn(main);
        when(inventory.getItemInOffHand()).thenReturn(off);
    }

    private PlayerToggleSneakEvent press() {
        PlayerToggleSneakEvent event = new PlayerToggleSneakEvent(player, true);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
            listener.onShift(event);
        }
        return event;
    }

    private void assertProgress(EquipmentSlot hand, ItemStack item) {
        ArgumentCaptor<ShiftProgressEvent> event = ArgumentCaptor.forClass(ShiftProgressEvent.class);
        verify(plugins).callEvent(event.capture());
        assertEquals(hand, event.getValue().getHand());
        assertSame(item, event.getValue().getItem());
        assertEquals(1, event.getValue().getCurrentProgress());
    }

    private ShiftAbility ability(String id, Material match) {
        return new ShiftAbility(id, item -> item.getType() == match) {
            @Override public void onActivate(Player player, ItemStack item) {}
            @Override public void onDeactivate(Player player) {}
            @Override public boolean isActive(Player player) { return false; }
        };
    }

    // Stub isAir() for the regression control: the real Paper Material.isAir()
    // requires a server registry that is intentionally absent in this unit test.
    @Test
    void registeredAirTypeMustNotBeShortCircuited() {
        Material airType = mock(Material.class);
        when(airType.isAir()).thenReturn(true);
        ItemStack empty = item(airType);
        hands(empty, empty);
        legacy.register(airType, mock(ShiftActivationHandler.class));
        press();
        assertProgress(EquipmentSlot.HAND, empty);
    }

    @Test
    void legacyAirRegistrationReceivesProgress() {
        hands(air, stick);
        legacy.register(Material.AIR, mock(ShiftActivationHandler.class));
        press();
        assertProgress(EquipmentSlot.HAND, air);
    }

    @Test
    void legacyAirActivationInvokesHandler() {
        hands(air, stick);
        ShiftActivationHandler handler = mock(ShiftActivationHandler.class);
        legacy.register(Material.AIR, handler);
        legacy.setMaxProgress(1);
        PlayerToggleSneakEvent sneak = press();
        ArgumentCaptor<ShiftActivationEvent> event = ArgumentCaptor.forClass(ShiftActivationEvent.class);
        verify(plugins).callEvent(event.capture());
        assertEquals(EquipmentSlot.HAND, event.getValue().getHand());
        assertSame(air, event.getValue().getItem());
        verify(handler).onActivation(player, air, sneak);
    }

    @Test
    void abilityPredicateCanMatchAir() {
        hands(air, stick);
        ShiftAbility ability = ability("empty-hand", Material.AIR);
        abilities.registerAbility(ability);
        assertSame(ability, abilities.findAbilityForItem(air).orElseThrow());
        press();
        assertProgress(EquipmentSlot.HAND, air);
    }

    @Test
    void legacyAirMainHandStillTakesPriorityOverMatchingOffHand() {
        hands(air, stick);
        legacy.register(Material.AIR, mock(ShiftActivationHandler.class));
        legacy.register(Material.STICK, mock(ShiftActivationHandler.class));
        press();
        assertProgress(EquipmentSlot.HAND, air);
    }

    @Test
    void predicateAirMainHandStillTakesPriorityOverMatchingOffHand() {
        hands(air, stick);
        abilities.registerAbility(ability("empty-hand", Material.AIR));
        legacy.register(Material.STICK, mock(ShiftActivationHandler.class));
        press();
        assertProgress(EquipmentSlot.HAND, air);
    }

    @Test
    void unmatchedMainHandFallsBackToAirOffHand() {
        hands(stick, air);
        abilities.registerAbility(ability("empty-hand", Material.AIR));
        press();
        assertProgress(EquipmentSlot.OFF_HAND, air);
    }

    @Test
    void ordinaryOffHandMatchWorksWhenAirMainHandIsUnregistered() {
        hands(air, stick);
        abilities.registerAbility(ability("stick", Material.STICK));
        press();
        assertProgress(EquipmentSlot.OFF_HAND, stick);
    }

    @Test
    void unmatchedAirDoesNotEmitProgress() {
        hands(air, air);
        abilities.registerAbility(ability("stick", Material.STICK));
        press();
        verifyNoInteractions(plugins);
    }

    @Test
    void lookupReturnsEmptyForNoMatchAndFindsRegisteredMatch() {
        ShiftAbility ability = ability("stick", Material.STICK);
        abilities.registerAbility(ability);
        abilities.registerAbility(ability("stone", Material.STONE));
        assertTrue(abilities.findAbilityForItem(air).isEmpty());
        assertSame(ability, abilities.findAbilityForItem(stick).orElseThrow());
        abilities.unregisterAbility("stick");
        assertTrue(abilities.findAbilityForItem(stick).isEmpty());
    }
}
