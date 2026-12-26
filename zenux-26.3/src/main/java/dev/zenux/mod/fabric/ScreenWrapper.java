package dev.zenux.mod.fabric;

import dev.zenux.mod.api.UiScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public class ScreenWrapper extends Screen {
   public final UiScreen ui;
   private boolean closed = false;

   public ScreenWrapper(UiScreen ui) {
      super(Component.literal(ui.title()));
      this.ui = ui;
   }

   protected void init() {
      this.ui.init(this.width, this.height);
   }

   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
      this.ui.render(new McGfx(g), mouseX, mouseY, delta);
      if (this.ui.closeDone() && Minecraft.getInstance().gui.screen() == this) {
         Minecraft.getInstance().gui.setScreen(null);
      }
   }

   public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
   }

   public boolean isPauseScreen() {
      return this.ui.pausesGame();
   }

   public void tick() {
      this.ui.tick();
   }

   public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
      return this.ui.isClosing() ? true : this.ui.mouseClicked(e.x(), e.y(), e.button());
   }

   public boolean mouseReleased(MouseButtonEvent e) {
      return this.ui.isClosing() ? true : this.ui.mouseReleased(e.x(), e.y(), e.button());
   }

   public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
      return this.ui.isClosing() ? true : this.ui.mouseDragged(e.x(), e.y(), e.button(), dx, dy);
   }

   public boolean mouseScrolled(double x, double y, double h, double v) {
      return this.ui.isClosing() ? true : this.ui.mouseScrolled(x, y, v);
   }

   public boolean keyPressed(KeyEvent e) {
      if (this.ui.isClosing()) {
         return true;
      } else if (this.ui.keyPressed(e.key(), e.modifiers())) {
         return true;
      } else if (e.key() == 256 && this.ui.closeOnEscape()) {
         this.onClose();
         return true;
      } else {
         return false;
      }
   }

   public boolean charTyped(CharacterEvent e) {
      if (this.ui.isClosing()) {
         return true;
      } else {
         String s = e.codepointAsString();
         boolean any = false;

         for (char c : s.toCharArray()) {
            any |= this.ui.charTyped(c);
         }

         return any;
      }
   }

   public boolean shouldCloseOnEsc() {
      return false;
   }

   public void onClose() {
      if (this.ui.closeMillis() > 0 && !this.ui.closeDone()) {
         this.ui.beginClose();
      } else {
         Minecraft.getInstance().gui.setScreen(null);
      }
   }

   public void removed() {
      if (!this.closed) {
         this.closed = true;
         this.ui.onClose();
      }
   }
}
