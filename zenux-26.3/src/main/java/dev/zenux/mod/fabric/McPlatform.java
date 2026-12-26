package dev.zenux.mod.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.zenux.mod.api.Platform;
import dev.zenux.mod.api.Seg;
import dev.zenux.mod.api.UiScreen;
import dev.zenux.mod.util.Links;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class McPlatform implements Platform {
   private final Minecraft mc = Minecraft.getInstance();
   private final Random random = new Random();

   @Override
   public int[] texturePixels(String path) {
      try {
         Minecraft mc = Minecraft.getInstance();
         Identifier id = Identifier.tryParse("minecraft:" + path);
         if (id == null) {
            return null;
         } else {
            Optional<Resource> res = mc.getResourceManager().getResource(id);
            if (res.isEmpty()) {
               return null;
            } else {
               int[] var10;
               try (InputStream in = res.get().open()) {
                  BufferedImage img = ImageIO.read(in);
                  if (img == null) {
                     return null;
                  }

                  int w = img.getWidth();
                  int h = img.getHeight();
                  int[] out = new int[2 + w * h];
                  out[0] = w;
                  out[1] = h;
                  img.getRGB(0, 0, w, h, out, 2, w);
                  var10 = out;
               }

               return var10;
            }
         }
      } catch (Throwable var13) {
         return null;
      }
   }

   @Override
   public void sound(String id, float volume, float pitch) {
      try {
         Identifier rl = Identifier.tryParse(id.contains(":") ? id : "minecraft:" + id);
         if (rl == null) {
            return;
         }

         SoundEvent ev = SoundEvent.createVariableRangeEvent(rl);
         this.mc.getSoundManager().play(SimpleSoundInstance.forUI(ev, Math.max(0.01F, pitch), Math.max(0.0F, Math.min(1.0F, volume))));
      } catch (Throwable var6) {
      }
   }

   @Override
   public void sendCommand(String command) {
      ClientPacketListener c = this.mc.getConnection();
      if (c != null) {
         c.sendCommand(command.startsWith("/") ? command.substring(1) : command);
      }
   }

   @Override
   public void localChat(List<Seg> segments) {
      MutableComponent out = Component.literal("");

      for (Seg s : segments) {
         Style st = Style.EMPTY.withBold(s.bold());
         if (s.rgb() >= 0) {
            st = st.withColor(s.rgb() & 16777215);
         }

         out.append(Component.literal(s.text()).withStyle(st));
      }

      this.mc.execute(() -> this.mc.gui.hud.getChat().addClientSystemMessage(out));
   }

   @Override
   public String playerName() {
      Player p = this.mc.player;
      return p == null ? "" : p.getGameProfile().name();
   }

   @Override
   public void openScreen(UiScreen screen) {
      this.mc.gui.setScreen(new ScreenWrapper(screen));
   }

   @Override
   public void closeScreen() {
      if (this.mc.gui.screen() instanceof ScreenWrapper w && w.ui.closeMillis() > 0 && !w.ui.closeDone()) {
         w.ui.beginClose();
      } else {
         this.mc.gui.setScreen(null);
      }
   }

   @Override
   public UiScreen currentScreen() {
      return this.mc.gui.screen() instanceof ScreenWrapper w ? w.ui : null;
   }

   @Override
   public boolean anyScreenOpen() {
      return this.mc.gui.screen() != null;
   }

   @Override
   public boolean inWorld() {
      return this.mc.player != null && this.mc.level != null;
   }

   @Override
   public Path configDir() {
      return FabricLoader.getInstance().getConfigDir();
   }

   @Override
   public void setClipboard(String text) {
      this.mc.keyboardHandler.setClipboard(text);
   }

   @Override
   public String getClipboard() {
      return this.mc.keyboardHandler.getClipboard();
   }

   @Override
   public void openLink(String url) {
      Links.open(url);
   }

   @Override
   public boolean shiftDown() {
      return InputConstants.isKeyDown(this.mc.getWindow(), 340) || InputConstants.isKeyDown(this.mc.getWindow(), 344);
   }

   @Override
   public void gameParticles(int type, int count) {
      if (this.mc.level != null && this.mc.player != null) {
         SimpleParticleType p = switch (type) {
            case 1 -> ParticleTypes.HEART;
            case 2 -> ParticleTypes.HAPPY_VILLAGER;
            case 3 -> ParticleTypes.TOTEM_OF_UNDYING;
            case 4 -> ParticleTypes.ENCHANT;
            default -> ParticleTypes.FIREWORK;
         };
         double x = this.mc.player.getX();
         double y = this.mc.player.getY() + 1.0;
         double z = this.mc.player.getZ();

         for (int i = 0; i < count; i++) {
            this.mc
               .level
               .addParticle(
                  p,
                  x + (this.random.nextDouble() - 0.5) * 3.0,
                  y + this.random.nextDouble() * 2.0,
                  z + (this.random.nextDouble() - 0.5) * 3.0,
                  (this.random.nextDouble() - 0.5) * 0.2,
                  this.random.nextDouble() * 0.3,
                  (this.random.nextDouble() - 0.5) * 0.2
               );
         }
      }
   }

   @Override
   public List<String[]> items() {
      List<String[]> out = new ArrayList<>();

      for (Item it : BuiltInRegistries.ITEM) {
         if (it != Items.AIR) {
            try {
               String id = BuiltInRegistries.ITEM.getKey(it).toString();
               out.add(new String[]{id, new ItemStack(it).getHoverName().getString()});
            } catch (Throwable var5) {
            }
         }
      }

      return out;
   }

   @Override
   public String menuKeyName() {
      try {
         return ZenuxClient.menuKeyName();
      } catch (Exception var2) {
         return "K";
      }
   }

   @Override
   public boolean has3d() {
      return false;
   }
}
