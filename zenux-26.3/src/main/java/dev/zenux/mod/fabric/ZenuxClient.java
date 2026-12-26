package dev.zenux.mod.fabric;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.zenux.mod.api.Seg;
import dev.zenux.mod.giveaway.Entry;
import dev.zenux.mod.giveaway.Giveaways;
import dev.zenux.mod.profit.ProfitTracker;
import java.util.List;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

public class ZenuxClient implements ClientModInitializer {
   private static KeyMapping openMenu;
   private static KeyMapping giveawaysKey;
   private static KeyMapping winKey;
   private static KeyMapping loseKey;
   private Component lastIn;
   private Component lastOut;
   private boolean lastHide;

   static String menuKeyName() {
      return openMenu == null ? "K" : openMenu.getTranslatedKeyMessage().getString().toUpperCase();
   }

   public void onInitializeClient() {
      dev.zenux.mod.Zenux.init(new McPlatform());
      Category cat = Category.register(Identifier.fromNamespaceAndPath("zenuxmod", "main"));
      openMenu = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zenuxmod.menu", 75, cat));
      giveawaysKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zenuxmod.giveaways", -1, cat));
      winKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zenuxmod.win", -1, cat));
      loseKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zenuxmod.lose", -1, cat));
      ClientTickEvents.END_CLIENT_TICK.register(mc -> {
         dev.zenux.mod.Zenux z = dev.zenux.mod.Zenux.get();

         while (openMenu.consumeClick()) {
            z.openMenu();
         }

         while (giveawaysKey.consumeClick()) {
            z.openGiveaways();
         }

         while (winKey.consumeClick()) {
            z.win();
         }

         while (loseKey.consumeClick()) {
            z.lose();
         }

         z.tick();
      });
      HudElementRegistry.addLast(
         Identifier.fromNamespaceAndPath("zenuxmod", "hud"), (g, delta) -> dev.zenux.mod.Zenux.get().renderHud(new McGfx(g), g.guiWidth(), g.guiHeight())
      );
      ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) -> {
         if (overlay) {
            return message;
         } else {
            if (message != this.lastIn) {
               this.look(message);
            }

            return this.lastOut != null ? this.lastOut : message;
         }
      });
      ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
         if (overlay) {
            return true;
         } else {
            if (message != this.lastIn && message != this.lastOut) {
               this.look(message);
            }

            return !this.lastHide;
         }
      });
      ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, time) -> {
         if (sender != null) {
            dev.zenux.mod.Zenux.get().onPlayerChat(sender.name(), signed != null ? signed.signedContent() : message.getString());
         } else {
            dev.zenux.mod.Zenux.get().onPlayerChat(null, message.getString());
         }
      });
      ClientSendMessageEvents.ALLOW_COMMAND.register(command -> dev.zenux.mod.Zenux.get().onCommand(command));
      ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> {
         dispatcher.register(ClientCommands.literal("win").executes(c -> {
            if (dev.zenux.mod.Zenux.cfg().streak.commands) {
               dev.zenux.mod.Zenux.get().win();
            } else {
               dev.zenux.mod.Zenux.platform().sendCommand("win");
            }
            return 1;
         }));
         dispatcher.register(ClientCommands.literal("lose").executes(c -> {
            if (dev.zenux.mod.Zenux.cfg().streak.commands) {
               dev.zenux.mod.Zenux.get().lose();
            } else {
               dev.zenux.mod.Zenux.platform().sendCommand("lose");
            }
            return 1;
         }));
         dispatcher.register(ClientCommands.literal("zenux").executes(c -> {
            dev.zenux.mod.Zenux.get().later(60L, () -> dev.zenux.mod.Zenux.get().openMenu());
            return 1;
         }));
         dispatcher.register(ClientCommands.literal("giveaways")
            .executes(c -> {
               dev.zenux.mod.Zenux.get().later(60L, () -> dev.zenux.mod.Zenux.get().openGiveaways());
               return 1;
            })
            .then(ClientCommands.literal("start").executes(c -> {
               dev.zenux.mod.Zenux.get().giveaways.start();
               return 1;
            }))
            .then(ClientCommands.literal("draw").executes(c -> {
               dev.zenux.mod.Zenux.get().giveaways.drawNow();
               return 1;
            }))
            .then(ClientCommands.literal("cancel").executes(c -> {
               dev.zenux.mod.Zenux.get().giveaways.cancel();
               return 1;
            }))
            .then(ClientCommands.literal("join").then(ClientCommands.argument("name", StringArgumentType.word()).executes(c -> {
               Giveaways gw = dev.zenux.mod.Zenux.get().giveaways;
               gw.add(StringArgumentType.getString(c, "name"), Entry.Source.MINECRAFT);
               return 1;
            }))));
      });
      ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> dev.zenux.mod.Zenux.get().shutdown());
   }

   private void look(Component message) {
      ProfitTracker.Result r = dev.zenux.mod.Zenux.get().onGameMessage(message.getString());
      this.lastIn = message;
      this.lastHide = r.hide();
      this.lastOut = r.replace() == null ? null : build(r.replace());
   }

   static Component build(List<Seg> segs) {
      MutableComponent out = Component.literal("");

      for (Seg s : segs) {
         Style st = Style.EMPTY.withBold(s.bold());
         if (s.rgb() >= 0) {
            st = st.withColor(s.rgb() & 16777215);
         }

         out.append(Component.literal(s.text()).withStyle(st));
      }

      return out;
   }
}
