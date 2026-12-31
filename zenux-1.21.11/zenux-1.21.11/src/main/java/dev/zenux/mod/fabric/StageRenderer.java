package dev.zenux.mod.fabric;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.zenux.mod.stage.Mesh;
import dev.zenux.mod.stage.Skins;
import dev.zenux.mod.stage.Stage;
import dev.zenux.mod.stage.Tiles;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import static org.lwjgl.opengl.GL33C.*;

/** The 3D stage, drawn with plain OpenGL. All GL state is put back afterwards so the game is not disturbed. */
public final class StageRenderer extends PictureInPictureRenderer<StageRenderer.State> {
   public static volatile boolean broken = false;

   private int shadowProg, skyProg, solidProg, glassProg, airProg, softenProg, downProg, upProg, gradeProg, lastProg;
   private int meshVao, emptyVao, vbo, fixedVbo, ibo, indexedQuads, stageUbo, passUbo, fbo;
   private int pointSampler, lineSampler, pixelSampler;
   private Target color, depth, air, soft, ldr, shadow, shadowDepth;
   private final Target[] bloom = new Target[6];
   private int tiles, skins;
   private int tilesVersion = -1, fixedVersion = -1, fixedQuads;
   private int outW, outH;
   private boolean outHigh, ready, hasPrev;
   private final Matrix4f prev = new Matrix4f();
   private final ByteBuffer info = ByteBuffer.allocateDirect(4096).order(ByteOrder.nativeOrder());

   public StageRenderer(MultiBufferSource.BufferSource buffers) {
      super(buffers);
   }

   @Override
   public Class<State> getRenderStateClass() {
      return State.class;
   }

   @Override
   protected String getTextureLabel() {
      return "zenux stage";
   }

   @Override
   protected void renderToTexture(State state, PoseStack stack) {
      if (broken) return;
      GlState saved = new GlState();
      try {
         GpuTextureView screen = RenderSystem.outputColorTextureOverride;
         init();
         draw(state.stage(), ((GlTexture) screen.texture()).glId(), screen.getWidth(0), screen.getHeight(0));
      } catch (Throwable e) {
         broken = true;
         System.err.println("[Zenux's Mod] 3D games turned off: " + e);
         e.printStackTrace();
      } finally {
         saved.restore();
      }
   }

   private static String text(String path) {
      try (InputStream in = StageRenderer.class.getResourceAsStream("/assets/zenuxmod/glsl/" + path)) {
         if (in == null) throw new IllegalStateException("missing shader " + path);
         return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      } catch (java.io.IOException e) {
         throw new IllegalStateException(e);
      }
   }

   private static int compile(int type, String path) {
      String src = text(path);
      for (String inc : new String[]{"stage", "pass"}) {
         String line = "#moj_import <zenuxmod:" + inc + ".glsl>";
         if (src.contains(line)) src = src.replace(line, text("include/" + inc + ".glsl"));
      }
      int s = glCreateShader(type);
      glShaderSource(s, src);
      glCompileShader(s);
      if (glGetShaderi(s, GL_COMPILE_STATUS) == GL_FALSE) throw new IllegalStateException(path + ": " + glGetShaderInfoLog(s));
      return s;
   }

   private static int program(String vsh, String fsh, String... samplers) {
      int v = compile(GL_VERTEX_SHADER, "stage/" + vsh + ".vsh");
      int f = compile(GL_FRAGMENT_SHADER, "stage/" + fsh + ".fsh");
      int p = glCreateProgram();
      glAttachShader(p, v);
      glAttachShader(p, f);
      glBindAttribLocation(p, 0, "Position");
      glBindAttribLocation(p, 1, "UV0");
      glBindAttribLocation(p, 2, "Color");
      glBindAttribLocation(p, 3, "Normal");
      glLinkProgram(p);
      glDeleteShader(v);
      glDeleteShader(f);
      if (glGetProgrami(p, GL_LINK_STATUS) == GL_FALSE) throw new IllegalStateException(fsh + ": " + glGetProgramInfoLog(p));
      int block = glGetUniformBlockIndex(p, "StageInfo");
      if (block != GL_INVALID_INDEX) glUniformBlockBinding(p, block, 0);
      block = glGetUniformBlockIndex(p, "PassInfo");
      if (block != GL_INVALID_INDEX) glUniformBlockBinding(p, block, 1);
      glUseProgram(p);
      for (int i = 0; i < samplers.length; i++) glUniform1i(glGetUniformLocation(p, samplers[i]), i);
      return p;
   }

   private static int sampler(int min, int mag) {
      int s = glGenSamplers();
      glSamplerParameteri(s, GL_TEXTURE_MIN_FILTER, min);
      glSamplerParameteri(s, GL_TEXTURE_MAG_FILTER, mag);
      glSamplerParameteri(s, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
      glSamplerParameteri(s, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
      return s;
   }

   private void init() {
      if (ready) return;
      shadowProg = program("shadow", "shadow", "TileSampler");
      skyProg = program("quad", "sky");
      solidProg = program("solid", "solid", "TileSampler", "ShadowSampler");
      glassProg = program("glass", "glass");
      airProg = program("quad", "air", "DepthSampler", "ShadowSampler");
      softenProg = program("quad", "soften", "InSampler");
      downProg = program("quad", "down", "InSampler");
      upProg = program("quad", "up", "InSampler");
      gradeProg = program("quad", "grade", "InSampler", "DepthSampler", "AirSampler", "BloomSampler");
      lastProg = program("quad", "last", "InSampler");
      meshVao = glGenVertexArrays();
      emptyVao = glGenVertexArrays();
      vbo = glGenBuffers();
      fixedVbo = glGenBuffers();
      ibo = glGenBuffers();
      stageUbo = glGenBuffers();
      passUbo = glGenBuffers();
      fbo = glGenFramebuffers();
      pointSampler = sampler(GL_NEAREST, GL_NEAREST);
      lineSampler = sampler(GL_LINEAR, GL_LINEAR);
      pixelSampler = sampler(GL_LINEAR_MIPMAP_LINEAR, GL_NEAREST);
      tiles = mipTexture(1024, 1024, 4);
      skins = mipTexture(Skins.W, Skins.H, Skins.MIPS);
      tilesVersion = -1;
      fixedVersion = -1;
      Skins.resend();
      ready = true;
   }

   private static int mipTexture(int w, int h, int levels) {
      int t = glGenTextures();
      glBindTexture(GL_TEXTURE_2D, t);
      for (int m = 0; m < levels; m++) {
         glTexImage2D(GL_TEXTURE_2D, m, GL_RGBA8, w >> m, h >> m, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
      }
      glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, levels - 1);
      return t;
   }

   private static void upload(int[] px, int level, int x, int y, int w, int h) {
      ByteBuffer b = MemoryUtil.memAlloc(w * h * 4);
      try {
         for (int i = 0; i < w * h; i++) {
            int c = px[i];
            b.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
         }
         b.flip();
         glTexSubImage2D(GL_TEXTURE_2D, level, x, y, w, h, GL_RGBA, GL_UNSIGNED_BYTE, b);
      } finally {
         MemoryUtil.memFree(b);
      }
   }

   private void pictures() {
      glActiveTexture(GL_TEXTURE0);
      if (tilesVersion != Tiles.version) {
         tilesVersion = Tiles.version;
         int[][] mips = Tiles.build();
         glBindTexture(GL_TEXTURE_2D, tiles);
         for (int m = 0; m < mips.length; m++) upload(mips[m], m, 0, 0, 1024 >> m, 1024 >> m);
      }
      glBindTexture(GL_TEXTURE_2D, skins);
      for (int[] big = Skins.nextBig(); big != null; big = Skins.nextBig()) {
         int x = big[0] % Skins.W;
         int row = big[0] / Skins.W * 128;
         int w = big[1];
         int h = big[2];
         int[] px = Arrays.copyOfRange(big, 3, big.length);
         for (int m = 0; m < 3; m++) {
            if (m > 0) px = Tiles.half(px, w >> (m - 1), h >> (m - 1));
            upload(px, m, x >> m, (Skins.BIG_Y + row) >> m, w >> m, h >> m);
         }
      }
      Integer slot;
      for (int k = 0; k < 600 && (slot = Skins.nextDirty()) != null; k++) {
         int[] px = Skins.get(slot).px;
         for (int m = 0; m < 3; m++) {
            int sz = 64 >> m;
            if (m > 0) px = Tiles.half(px, sz * 2, sz * 2);
            upload(px, m, slot % 32 * sz, slot / 32 * sz, sz, sz);
         }
      }
   }

   private void sizes(int w, int h, boolean high) {
      if (color != null && outW == w && outH == h && outHigh == high) return;
      freeTargets();
      outW = w;
      outH = h;
      outHigh = high;
      float k = high ? 1.0F : 0.75F;
      int rw = Math.round(w * k);
      int rh = Math.round(h * k);
      glActiveTexture(GL_TEXTURE0);
      color = new Target(GL_RGBA16F, rw, rh);
      depth = new Target(GL_DEPTH_COMPONENT32F, rw, rh);
      air = new Target(GL_RGBA16F, high ? rw / 2 : 1, high ? rh / 2 : 1);
      soft = new Target(GL_RGBA16F, high ? rw / 2 : 1, high ? rh / 2 : 1);
      ldr = new Target(GL_RGBA8, rw, rh);
      for (int i = 0; i < 6; i++) bloom[i] = new Target(GL_RGBA16F, rw >> (i + 1), rh >> (i + 1));
      int sm = high ? 3072 : 1024;
      shadow = new Target(GL_R32F, sm, sm);
      shadowDepth = new Target(GL_DEPTH_COMPONENT32F, sm, sm);
      hasPrev = false;
   }

   private void freeTargets() {
      for (Target t : new Target[]{color, depth, air, soft, ldr, shadow, shadowDepth}) {
         if (t != null) glDeleteTextures(t.id);
      }
      for (int i = 0; i < 6; i++) {
         if (bloom[i] != null) glDeleteTextures(bloom[i].id);
         bloom[i] = null;
      }
      color = null;
   }

   private void put(Matrix4f m) {
      m.get(info);
      info.position(info.position() + 64);
   }

   private void v4(float a, float b, float c, float d) {
      info.putFloat(a).putFloat(b).putFloat(c).putFloat(d);
   }

   private void uniform(int binding, int buffer) {
      info.flip();
      glBindBuffer(GL_UNIFORM_BUFFER, buffer);
      glBufferData(GL_UNIFORM_BUFFER, info, GL_STREAM_DRAW);
      glBindBufferBase(GL_UNIFORM_BUFFER, binding, buffer);
   }

   private void indices(int quads) {
      glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
      if (quads <= indexedQuads) return;
      IntBuffer b = MemoryUtil.memAllocInt(quads * 6);
      try {
         for (int q = 0; q < quads; q++) {
            int v = q * 4;
            b.put(v).put(v + 1).put(v + 2).put(v + 2).put(v + 3).put(v);
         }
         b.flip();
         glBufferData(GL_ELEMENT_ARRAY_BUFFER, b, GL_STATIC_DRAW);
         indexedQuads = quads;
      } finally {
         MemoryUtil.memFree(b);
      }
   }

   private void quads(int buffer, int quads) {
      if (quads <= 0) return;
      glBindBuffer(GL_ARRAY_BUFFER, buffer);
      glVertexAttribPointer(0, 3, GL_FLOAT, false, Mesh.STRIDE, 0L);
      glVertexAttribPointer(1, 2, GL_FLOAT, false, Mesh.STRIDE, 12L);
      glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, Mesh.STRIDE, 20L);
      glVertexAttribPointer(3, 4, GL_BYTE, true, Mesh.STRIDE, 24L);
      glDrawElements(GL_TRIANGLES, quads * 6, GL_UNSIGNED_INT, 0L);
   }

   private void mesh(Mesh m) {
      if (m.quads == 0) return;
      glBindBuffer(GL_ARRAY_BUFFER, vbo);
      glBufferData(GL_ARRAY_BUFFER, m.data(), GL_STREAM_DRAW);
      quads(vbo, m.quads);
   }

   private void target(int colorTex, int depthTex, int w, int h) {
      glBindFramebuffer(GL_FRAMEBUFFER, fbo);
      glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colorTex, 0);
      glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTex, 0);
      int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
      if (status != GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("framebuffer " + status);
      glViewport(0, 0, w, h);
   }

   private static void bind(int unit, int texture, int sampler) {
      glActiveTexture(GL_TEXTURE0 + unit);
      glBindTexture(GL_TEXTURE_2D, texture);
      glBindSampler(unit, sampler);
   }

   private static void depthMode(boolean test, boolean write) {
      if (test) glEnable(GL_DEPTH_TEST); else glDisable(GL_DEPTH_TEST);
      glDepthFunc(GL_GEQUAL);
      glDepthMask(write);
   }

   private static void fullScreen() {
      glDrawArrays(GL_TRIANGLES, 0, 3);
   }

   private void post(int prog, Target src, Target dst, float a, float b, boolean add) {
      info.clear();
      v4(1.0F / src.w, 1.0F / src.h, a, b);
      uniform(1, passUbo);
      if (add) glEnable(GL_BLEND); else glDisable(GL_BLEND);
      glBlendFunc(GL_ONE, GL_ONE);
      target(dst.id, 0, dst.w, dst.h);
      glUseProgram(prog);
      bind(0, src.id, lineSampler);
      fullScreen();
   }

   private void draw(Stage s, int screen, int screenW, int screenH) {
      glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
      glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
      glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
      glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
      glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
      sizes(screenW, screenH, s.high);
      pictures();

      glDisable(GL_SCISSOR_TEST);
      glDisable(GL_CULL_FACE);
      glDisable(GL_BLEND);
      glDisable(GL_STENCIL_TEST);
      glDisable(GL_POLYGON_OFFSET_FILL);
      glDisable(GL_COLOR_LOGIC_OP);
      glColorMask(true, true, true, true);

      glBindVertexArray(meshVao);
      for (int i = 0; i < 4; i++) glEnableVertexAttribArray(i);
      if (s.fixed != null && fixedVersion != s.fixedVersion) {
         glBindBuffer(GL_ARRAY_BUFFER, fixedVbo);
         glBufferData(GL_ARRAY_BUFFER, s.fixed.data(), GL_STATIC_DRAW);
         fixedQuads = s.fixed.quads;
         fixedVersion = s.fixedVersion;
      }
      indices(Math.max(1, Math.max(Math.max(fixedQuads, s.blocks.quads), Math.max(s.players.quads, s.glass.quads))));

      Matrix4f view = new Matrix4f().setLookAlong(s.fx, s.fy, s.fz, s.ux, s.uy, s.uz).translate(-s.eyeX, -s.eyeY, -s.eyeZ);
      // near and far are swapped on purpose: nearer things get the bigger depth value
      Matrix4f vp = new Matrix4f().setPerspective((float) Math.toRadians(s.fov), (float) outW / outH, 420.0F, 0.25F, false).mul(view);
      if (!hasPrev || s.cut) prev.set(vp);
      Vector3f sun = new Vector3f(s.sunDir[0], s.sunDir[1], s.sunDir[2]).normalize();
      float rch = s.shadowReach;
      Matrix4f fromSun = new Matrix4f().setLookAt(sun.x * rch * 2.5F, sun.y * rch * 2.5F, sun.z * rch * 2.5F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.01F);
      Vector3f mid = fromSun.transformDirection(new Vector3f(s.shadowX, s.shadowY, s.shadowZ));
      float texel = 2.0F * rch / shadow.w;
      Matrix4f sm = new Matrix4f()
         .translate(0.5F, 0.5F, 0.0F)
         .scale(0.5F, 0.5F, 1.0F)
         .mul(new Matrix4f().setOrtho(-rch, rch, -rch, rch, 1.0F, rch * 5.0F, true))
         .translate(-Math.round(mid.x / texel) * texel, -Math.round(mid.y / texel) * texel, -mid.z)
         .mul(fromSun);
      this.info.clear();
      this.put(vp);
      this.put(new Matrix4f(vp).invert());
      this.put(this.prev);
      this.put(sm);
      this.v4(s.eyeX, s.eyeY, s.eyeZ, s.time);
      this.v4(sun.x, sun.y, sun.z, 1.0F / this.shadow.w);
      this.v4(s.sun[0], s.sun[1], s.sun[2], s.beams);
      this.v4(s.sky[0], s.sky[1], s.sky[2], s.fogDensity);
      this.v4(s.ground[0], s.ground[1], s.ground[2], s.lavaY);
      this.v4(s.fog[0], s.fog[1], s.fog[2], 0.0F);
      this.v4(s.low[0], s.low[1], s.low[2], s.high ? 1.0F : 0.0F);
      this.v4(s.exposure, s.vignette, s.blur, s.flash);
      this.v4(this.color.w, this.color.h, s.lightCount, s.bloom);

      for (int half = 0; half < 2; half++) {
         for (int i = 0; i < 24; i++) {
            int o = i * 8 + half * 4;
            boolean on = i < s.lightCount;
            this.v4(on ? s.lights[o] : 0.0F, on ? s.lights[o + 1] : 0.0F, on ? s.lights[o + 2] : 0.0F, half == 1 ? s.floorReach : (on ? s.lights[o + 3] : 1.0F));
         }
      }

      this.v4(s.skyTop[0], s.skyTop[1], s.skyTop[2], s.stars);
      this.v4(s.skyLow[0], s.skyLow[1], s.skyLow[2], s.clouds);
      this.v4(s.cloud[0], s.cloud[1], s.cloud[2], s.broken);
      this.v4(s.aurora[0], s.aurora[1], s.aurora[2], s.auroras);
      this.v4(s.beamTint[0], s.beamTint[1], s.beamTint[2], s.lakeKind);
      this.v4(s.lakeDark[0], s.lakeDark[1], s.lakeDark[2], s.lakeSpeed);
      this.v4(s.lakeMid[0], s.lakeMid[1], s.lakeMid[2], 0.0F);
      this.v4(s.lakeHot[0], s.lakeHot[1], s.lakeHot[2], 0.0F);
      this.v4(s.lakeTop[0], s.lakeTop[1], s.lakeTop[2], 0.0F);
      prev.set(vp);
      hasPrev = true;
      uniform(0, stageUbo);

      // shadow map
      target(shadow.id, shadowDepth.id, shadow.w, shadow.h);
      depthMode(true, true);
      glClearBufferfv(GL_COLOR, 0, new float[]{1.0F, 0.0F, 0.0F, 1.0F});
      glClearBufferfv(GL_DEPTH, 0, new float[]{0.0F});
      glUseProgram(shadowProg);
      bind(0, tiles, pointSampler);
      quads(fixedVbo, s.fixed == null ? 0 : Math.min(fixedQuads, s.fixedShadow));
      mesh(s.blocks);
      bind(0, skins, pointSampler);
      mesh(s.players);

      // sky
      target(color.id, 0, color.w, color.h);
      depthMode(false, false);
      glClearBufferfv(GL_COLOR, 0, new float[]{0.0F, 0.0F, 0.0F, 1.0F});
      glUseProgram(skyProg);
      glBindVertexArray(emptyVao);
      fullScreen();

      // world
      glBindVertexArray(meshVao);
      target(color.id, depth.id, color.w, color.h);
      depthMode(true, true);
      glClearBufferfv(GL_DEPTH, 0, new float[]{0.0F});
      glUseProgram(solidProg);
      bind(1, shadow.id, pointSampler);
      bind(0, skins, pixelSampler);
      mesh(s.players);
      bind(0, tiles, pixelSampler);
      mesh(s.blocks);
      quads(fixedVbo, s.fixed == null ? 0 : fixedQuads);
      if (s.glass.quads > 0) {
         depthMode(true, false);
         glEnable(GL_BLEND);
         glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
         glUseProgram(glassProg);
         mesh(s.glass);
         glDisable(GL_BLEND);
      }

      // effects
      glBindVertexArray(emptyVao);
      depthMode(false, false);
      if (s.high) {
         target(air.id, 0, air.w, air.h);
         glUseProgram(airProg);
         bind(0, depth.id, pointSampler);
         bind(1, shadow.id, pointSampler);
         fullScreen();
         post(softenProg, air, soft, 0.0F, 0.0F, false);
      }
      int levels = s.high ? 6 : 4;
      for (int i = 0; i < levels; i++) {
         post(downProg, i == 0 ? color : bloom[i - 1], bloom[i], i == 0 ? 0.75F : 0.0F, 0.0F, false);
      }
      for (int i = levels - 1; i > 0; i--) {
         post(upProg, bloom[i], bloom[i - 1], 0.0F, 0.85F, true);
      }
      glDisable(GL_BLEND);
      target(ldr.id, 0, ldr.w, ldr.h);
      glUseProgram(gradeProg);
      bind(0, color.id, lineSampler);
      bind(1, depth.id, pointSampler);
      bind(2, soft.id, lineSampler);
      bind(3, bloom[0].id, lineSampler);
      fullScreen();

      info.clear();
      v4(1.0F / ldr.w, 1.0F / ldr.h, s.time, 0.0F);
      uniform(1, passUbo);
      target(screen, 0, screenW, screenH);
      glUseProgram(lastProg);
      bind(0, ldr.id, lineSampler);
      fullScreen();
   }

   @Override
   public void close() {
      super.close();
      if (!ready) return;
      freeTargets();
      for (int p : new int[]{shadowProg, skyProg, solidProg, glassProg, airProg, softenProg, downProg, upProg, gradeProg, lastProg}) glDeleteProgram(p);
      for (int b : new int[]{vbo, fixedVbo, ibo, stageUbo, passUbo}) glDeleteBuffers(b);
      for (int t : new int[]{tiles, skins}) glDeleteTextures(t);
      for (int m : new int[]{pointSampler, lineSampler, pixelSampler}) glDeleteSamplers(m);
      glDeleteVertexArrays(meshVao);
      glDeleteVertexArrays(emptyVao);
      glDeleteFramebuffers(fbo);
      indexedQuads = 0;
      ready = false;
   }

   public record State(Stage stage, int x0, int y0, int x1, int y1, float scale, ScreenRectangle scissorArea, ScreenRectangle bounds)
      implements PictureInPictureRenderState {
      public State(Stage s) {
         this(s, s.x0, s.y0, s.x1, s.y1, 1.0F, null, PictureInPictureRenderState.getBounds(s.x0, s.y0, s.x1, s.y1, null));
      }
   }

   private static final class Target {
      final int id, w, h;

      Target(int format, int w, int h) {
         this.w = Math.max(1, w);
         this.h = Math.max(1, h);
         this.id = glGenTextures();
         boolean depth = format == GL_DEPTH_COMPONENT32F;
         glBindTexture(GL_TEXTURE_2D, this.id);
         glTexImage2D(GL_TEXTURE_2D, 0, format, this.w, this.h, 0,
            depth ? GL_DEPTH_COMPONENT : format == GL_R32F ? GL_RED : GL_RGBA,
            depth || format == GL_R32F || format == GL_RGBA16F ? GL_FLOAT : GL_UNSIGNED_BYTE, (ByteBuffer) null);
         glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
      }
   }

   /** Remembers the game's GL state so it can be restored exactly. */
   private static final class GlState {
      private static final int[] FLAGS = {GL_BLEND, GL_DEPTH_TEST, GL_CULL_FACE, GL_SCISSOR_TEST, GL_STENCIL_TEST, GL_POLYGON_OFFSET_FILL, GL_COLOR_LOGIC_OP};
      private static final int[] PIXEL = {GL_UNPACK_ROW_LENGTH, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_PIXELS, GL_UNPACK_ALIGNMENT};
      private final boolean[] on = new boolean[FLAGS.length];
      private final int[] pixel = new int[PIXEL.length];
      private final int[] tex = new int[4], samplers = new int[4];
      private final int[] ubo = new int[2], uboStart = new int[2], uboSize = new int[2];
      private final int[] viewport = new int[4], mask = new int[4];
      private final int drawFbo = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), readFbo = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
      private final int program = glGetInteger(GL_CURRENT_PROGRAM), vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
      private final int array = glGetInteger(GL_ARRAY_BUFFER_BINDING), uniform = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
      private final int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING), active = glGetInteger(GL_ACTIVE_TEXTURE);
      private final int depthFunc = glGetInteger(GL_DEPTH_FUNC), depthMask = glGetInteger(GL_DEPTH_WRITEMASK);
      private final int srcRgb = glGetInteger(GL_BLEND_SRC_RGB), dstRgb = glGetInteger(GL_BLEND_DST_RGB);
      private final int srcA = glGetInteger(GL_BLEND_SRC_ALPHA), dstA = glGetInteger(GL_BLEND_DST_ALPHA);

      GlState() {
         for (int i = 0; i < FLAGS.length; i++) on[i] = glIsEnabled(FLAGS[i]);
         for (int i = 0; i < PIXEL.length; i++) pixel[i] = glGetInteger(PIXEL[i]);
         for (int i = 0; i < 4; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            tex[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
            samplers[i] = glGetInteger(GL_SAMPLER_BINDING);
         }
         for (int i = 0; i < 2; i++) {
            ubo[i] = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, i);
            uboStart[i] = glGetIntegeri(GL_UNIFORM_BUFFER_START, i);
            uboSize[i] = glGetIntegeri(GL_UNIFORM_BUFFER_SIZE, i);
         }
         glGetIntegerv(GL_VIEWPORT, viewport);
         glGetIntegerv(GL_COLOR_WRITEMASK, mask);
      }

      void restore() {
         glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFbo);
         glBindFramebuffer(GL_READ_FRAMEBUFFER, readFbo);
         glUseProgram(program);
         glBindVertexArray(vao);
         glBindBuffer(GL_ARRAY_BUFFER, array);
         for (int i = 0; i < 2; i++) {
            if (ubo[i] != 0 && uboSize[i] > 0) glBindBufferRange(GL_UNIFORM_BUFFER, i, ubo[i], uboStart[i], uboSize[i]);
            else glBindBufferBase(GL_UNIFORM_BUFFER, i, ubo[i]);
         }
         glBindBuffer(GL_UNIFORM_BUFFER, uniform);
         glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
         for (int i = 0; i < 4; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, tex[i]);
            glBindSampler(i, samplers[i]);
         }
         glActiveTexture(active);
         for (int i = 0; i < FLAGS.length; i++) {
            if (on[i]) glEnable(FLAGS[i]); else glDisable(FLAGS[i]);
         }
         for (int i = 0; i < PIXEL.length; i++) glPixelStorei(PIXEL[i], pixel[i]);
         glDepthFunc(depthFunc);
         glDepthMask(depthMask != 0);
         glBlendFuncSeparate(srcRgb, dstRgb, srcA, dstA);
         glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
         glColorMask(mask[0] != 0, mask[1] != 0, mask[2] != 0, mask[3] != 0);
      }
   }
}
