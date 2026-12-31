package dev.zenux.mod.fabric;

import dev.zenux.mod.api.Gfx;
import dev.zenux.mod.giveaway.games.Sprites;
import dev.zenux.mod.stage.Stage;
import java.lang.reflect.Field;
import java.util.HashMap;
import net.minecraft.client.gui.render.state.GuiRenderState;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

public class McGfx implements Gfx {
   private static Field renderStateField;
   private final GuiGraphics g;
   private final Minecraft mc = Minecraft.getInstance();
   private static final Map<String, ItemStack> STACKS = new HashMap<>();

   public McGfx(GuiGraphics g) {
      this.g = g;
   }

   @Override
   public void fill(int x1, int y1, int x2, int y2, int argb) {
      if (x2 > x1 && y2 > y1 && argb >>> 24 != 0) {
         this.g.fill(x1, y1, x2, y2, argb);
      }
   }

   @Override
   public void gradientV(int x1, int y1, int x2, int y2, int top, int bottom) {
      if (x2 > x1 && y2 > y1) {
         this.g.fillGradient(x1, y1, x2, y2, top, bottom);
      }
   }

   @Override
   public void text(String s, int x, int y, int argb, boolean shadow) {
      if (argb >>> 24 == 0) {
         argb |= -16777216;
      }

      if (argb >>> 24 >= 8) {
         this.g.drawString(this.mc.font, s, x, y, argb, shadow);
      }
   }

   @Override
   public int textWidth(String s) {
      return this.mc.font.width(s);
   }

   @Override
   public int width() {
      return this.g.guiWidth();
   }

   @Override
   public int height() {
      return this.g.guiHeight();
   }

   @Override
   public void push() {
      this.g.pose().pushMatrix();
   }

   @Override
   public void pop() {
      this.g.pose().popMatrix();
   }

   @Override
   public void translate(float x, float y) {
      this.g.pose().translate(x, y);
   }

   @Override
   public void scale(float sx, float sy) {
      this.g.pose().scale(sx, sy);
   }

   @Override
   public void rotate(float degrees) {
      this.g.pose().rotate((float)Math.toRadians(degrees));
   }

   @Override
   public void scissor(int x1, int y1, int x2, int y2) {
      this.g.enableScissor(x1, y1, x2, y2);
   }

   @Override
   public void noScissor() {
      this.g.disableScissor();
   }

   @Override
   public void face(String name, int x, int y, int size) {
      try {
         if (dev.zenux.mod.Zenux.cfg().menu.webSkins) {
            ClientPacketListener c = this.mc.getConnection();
            PlayerInfo info = c == null ? null : c.getPlayerInfo(name);
            if (info != null) {
               PlayerFaceRenderer.draw(this.g, info.getSkin(), x, y, size);
               return;
            }
         }
      } catch (Throwable var7) {
      }

      Sprites.face(this, x, y, size, name);
   }

   @Override
   public void item(String id, int x, int y) {
      ItemStack st = STACKS.computeIfAbsent(id, k -> {
         try {
            Identifier rl = Identifier.tryParse(k);
            return rl == null ? ItemStack.EMPTY : new ItemStack((ItemLike)BuiltInRegistries.ITEM.getValue(rl));
         } catch (Throwable var2x) {
            return ItemStack.EMPTY;
         }
      });
      if (!st.isEmpty()) {
         this.g.renderItem(st, x, y);
      }
   }


   @Override
   public boolean can3d() {
      return !StageRenderer.broken;
   }

   @Override
   public boolean scene(Stage stage) {
      if (StageRenderer.broken) return false;
      try {
         if (renderStateField == null) {
            // looked up by type, because field names differ in the built game
            for (Field f : GuiGraphics.class.getDeclaredFields()) {
               if (f.getType() == GuiRenderState.class) {
                  f.setAccessible(true);
                  renderStateField = f;
                  break;
               }
            }
         }
         ((GuiRenderState) renderStateField.get(this.g)).submitPicturesInPictureState(new StageRenderer.State(stage));
         return true;
      } catch (Throwable e) {
         StageRenderer.broken = true;
         e.printStackTrace();
         return false;
      }
   }
}
