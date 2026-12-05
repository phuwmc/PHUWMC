package com.phuwmc.core.core.gui;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Minecraft's own pop-up forms (dialogs, since 1.21.6): text boxes, option lists and
 * buttons, used for reasons, durations and searches instead of typing into chat.
 *
 * Each button works once, only for the player the form was shown to, and only for
 * 10 minutes; the answer is handed back on the main thread.
 */
public final class Forms {

    private static final Duration LIFETIME = Duration.ofMinutes(10);

    private Forms() {
    }

    public static DialogInput text(String key, Component label, String initial, int maxLength) {
        return DialogInput.text(key, label).initial(initial == null ? "" : initial).maxLength(Math.max(1, maxLength))
                .width(300).build();
    }

    /** An option list. options = {id, label} pairs; the first is selected. */
    public static DialogInput choice(String key, Component label, List<String[]> options, String selected) {
        List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
        boolean any = false;
        for (String[] o : options) {
            boolean initial = !any && (selected == null || o[0].equals(selected));
            any |= initial;
            entries.add(SingleOptionDialogInput.OptionEntry.create(o[0], Component.text(o[1]), initial));
        }
        return DialogInput.singleOption(key, label, entries).width(300).build();
    }

    /**
     * Shows a form with a confirm and a cancel button.
     *
     * @param onConfirm gets the player and the answers (read with {@code view.getText(key)})
     * @param onCancel  run when they press cancel (not when they press Esc); may be null
     */
    public static void show(Plugin plugin, Player player, Component title, List<Component> body, List<DialogInput> inputs,
                            Component confirm, Component cancel, BiConsumer<Player, DialogResponseView> onConfirm,
                            Runnable onCancel) {
        UUID owner = player.getUniqueId();
        ClickCallback.Options once = ClickCallback.Options.builder().uses(1).lifetime(LIFETIME).build();
        ActionButton yes = ActionButton.create(confirm, null, 150, DialogAction.customClick((view, audience) -> {
            if (audience instanceof Player p && p.getUniqueId().equals(owner)) {
                runSync(plugin, () -> {
                    if (p.isOnline()) {
                        onConfirm.accept(p, view);
                    }
                });
            }
        }, once));
        ActionButton no = ActionButton.create(cancel, null, 150, DialogAction.customClick((view, audience) -> {
            if (onCancel != null && audience instanceof Player p && p.getUniqueId().equals(owner)) {
                runSync(plugin, onCancel);
            }
        }, once));
        List<DialogBody> bodies = new ArrayList<>();
        for (Component line : body) {
            bodies.add(DialogBody.plainMessage(line));
        }
        DialogBase base = DialogBase.builder(title).canCloseWithEscape(true).body(bodies).inputs(inputs).build();
        Dialog dialog = Dialog.create(b -> b.empty().base(base).type(DialogType.confirmation(yes, no)));
        player.closeInventory();
        player.showDialog(dialog);
    }

    private static void runSync(Plugin plugin, Runnable task) {
        if (plugin.getServer().isPrimaryThread()) {
            task.run();
        } else {
            plugin.getServer().getScheduler().runTask(plugin, task);
        }
    }
}
