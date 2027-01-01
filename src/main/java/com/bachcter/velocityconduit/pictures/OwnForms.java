package com.bachcter.velocityconduit.pictures;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Map;

/**
 * The items whose form is in no file of the game, only the picture that lies around them: chests, shulker boxes, heads, banners, shields,
 * the conduit, the pot and the copper golem. Each is a few boxes; lengths are sixteenths of a block. One that is missing here keeps the
 * drawing of Weditor.
 */
final class OwnForms {
   private static final Map<String, Integer> DYES = Map.ofEntries(
      Map.entry("white", 0xF9FFFE), Map.entry("orange", 0xF9801D), Map.entry("magenta", 0xC74EBD), Map.entry("light_blue", 0x3AB3DA),
      Map.entry("yellow", 0xFED83D), Map.entry("lime", 0x80C71F), Map.entry("pink", 0xF38BAA), Map.entry("gray", 0x474F52),
      Map.entry("light_gray", 0x9D9D97), Map.entry("cyan", 0x169C9C), Map.entry("purple", 0x8932B8), Map.entry("blue", 0x3C44AA),
      Map.entry("brown", 0x835432), Map.entry("green", 0x5E7C16), Map.entry("red", 0xB02E26), Map.entry("black", 0x1D1D21));

   private final Painter painter;
   private final boolean lit;
   private final Surface surface;
   private final int[] tint;

   private OwnForms(Painter painter, boolean lit, Surface surface, int[] tint) {
      this.painter = painter;
      this.lit = lit;
      this.surface = surface;
      this.tint = tint;
   }

   static void put(Painter painter, JsonObject what, Space at, boolean lit, GameModels game) throws IOException {
      String kind = GameModels.name(what, "type"), texture = GameModels.name(what, "texture");
      switch (kind) {
         case "chest" -> {
            OwnForms chest = with(painter, lit, game, "chest/" + texture, null);
            if (chest != null) {
               Space lid = at.then(move(0, 9, 1));
               chest.box(at, 0, 19, 1, 0, 1, 14, 10, 14, 0);
               chest.box(lid, 0, 0, 1, 0, 0, 14, 5, 14, 0);
               chest.box(lid, 0, 0, 7, -2, 14, 2, 4, 1, 0);
            }
         }
         case "shulker_box" -> {
            OwnForms box = with(painter, lit, game, "shulker/" + texture, null);
            if (box != null) {
               Space middle = at.then(move(0, 24, 0));
               box.box(middle, 0, 28, -8, -8, -8, 16, 8, 16, 0);
               box.box(middle, 0, 0, -8, -16, -8, 16, 12, 16, 0);
            }
         }
         case "player_head" -> head(painter, at, lit, game, "player/wide/steve", true);
         case "head" -> {
            String whose = GameModels.name(what, "kind");
            switch (whose) {
               case "dragon" -> dragon(painter, at, lit, game);
               case "piglin" -> piglin(painter, at, lit, game);
               case "player" -> head(painter, at, lit, game, "player/wide/steve", true);
               default -> head(painter, at, lit, game, (whose.equals("wither_skeleton") ? "skeleton" : whose) + "/" + whose, whose.equals("zombie"));
            }
         }
         case "banner" -> {
            OwnForms stand = with(painter, lit, game, "banner/banner_base", null), cloth = with(painter, lit, game, "banner/base", GameModels.rgb(DYES.getOrDefault(GameModels.name(what, "color"), 0xF9FFFE)));
            if (stand != null && cloth != null) {
               stand.box(at, 44, 0, -1, -42, -1, 2, 42, 2, 0);
               stand.box(at, 0, 42, -10, -44, -1, 20, 2, 2, 0);
               stand.box(at.then(move(0, -44, 0)), 0, 0, -10, 0, -2, 20, 40, 1, 0);
               cloth.box(at.then(move(0, -44, -.02)), 0, 0, -10, 0, -2, 20, 40, 1, 0);
            }
         }
         case "shield" -> {
            OwnForms shield = with(painter, lit, game, game.has("textures/entity/shield/shield_base_nopattern.png") ? "shield/shield_base_nopattern" : "shield_base_nopattern", null);
            if (shield != null) {
               shield.box(at, 0, 0, -6, -11, -2, 12, 22, 1, 0);
               shield.box(at, 26, 0, -1, -3, -1, 2, 6, 6, 0);
            }
         }
         case "conduit" -> {
            OwnForms shell = with(painter, lit, game, "conduit/base", null);
            if (shell != null) {
               shell.box(at, 0, 0, -3, -3, -3, 6, 6, 6, 0);
            }
         }
         case "decorated_pot" -> pot(painter, at, lit, game);
         case "copper_golem_statue" -> golem(painter, at, lit, game, texture);
         default -> game.unknown(); // a form of a game to come
      }
   }

   private static OwnForms with(Painter painter, boolean lit, GameModels game, String name, int[] tint) throws IOException {
      Surface surface = game.surface("textures/entity/" + name + ".png", false);
      return surface == null ? null : new OwnForms(painter, lit, surface, tint);
   }

   private static void head(Painter painter, Space at, boolean lit, GameModels game, String name, boolean hat) throws IOException {
      OwnForms head = with(painter, lit, game, name, null);
      if (head != null) {
         head.box(at, 0, 0, -4, -8, -4, 8, 8, 8, 0);
         if (hat) {
            head.box(at, 32, 0, -4, -8, -4, 8, 8, 8, .25);
         }
      }
   }

   private static void dragon(Painter painter, Space at, boolean lit, GameModels game) throws IOException {
      OwnForms head = with(painter, lit, game, "enderdragon/dragon", null);
      if (head != null) {
         Space here = at.then(move(0, -7.986666, 0)).then(Space.scale(.75, .75, .75));
         head.box(here, 176, 44, -6, -1, -24, 12, 5, 16, 0);
         head.box(here, 112, 30, -8, -8, -10, 16, 16, 16, 0);
         for (int side : new int[]{-5, 3}) {
            head.box(here, 0, 0, side, -12, -4, 2, 4, 6, 0);
            head.box(here, 112, 0, side, -3, -22, 2, 2, 4, 0);
         }
         head.box(here.then(move(0, 4, -8)).then(Space.turn('x', 11.46)), 176, 65, -6, 0, -16, 12, 4, 16, 0);
      }
   }

   private static void piglin(Painter painter, Space at, boolean lit, GameModels game) throws IOException {
      OwnForms head = with(painter, lit, game, "piglin/piglin", null);
      if (head != null) {
         head.box(at, 0, 0, -5, -8, -4, 10, 8, 8, 0);
         head.box(at, 31, 1, -2, -4, -5, 4, 4, 1, 0);
         head.box(at, 2, 4, 2, -2, -5, 1, 2, 1, 0);
         head.box(at, 2, 0, -3, -2, -5, 1, 2, 1, 0);
         head.box(at.then(move(4.5, -6, 0)).then(Space.turn('z', -30)), 51, 6, 0, 0, -2, 1, 5, 4, 0);
         head.box(at.then(move(-4.5, -6, 0)).then(Space.turn('z', 30)), 39, 6, -1, 0, -2, 1, 5, 4, 0);
      }
   }

   private static void pot(Painter painter, Space at, boolean lit, GameModels game) throws IOException {
      OwnForms base = with(painter, lit, game, "decorated_pot/decorated_pot_base", null), side = with(painter, lit, game, "decorated_pot/decorated_pot_side", null);
      if (base == null || side == null) {
         return;
      }
      Space neck = at.then(move(0, 37, 16)).then(Space.turn('x', 180));
      base.box(neck, 0, 0, 4, 17, 4, 8, 3, 8, -.1);
      base.box(neck, 0, 5, 5, 20, 5, 6, 1, 6, .2);
      base.box(at.then(move(1, 16, 1)), -14, 13, 0, 0, 0, 14, 0, 14, 0);
      double[] whole = {1 / 16.0, 0, 15 / 16.0, 1};
      double a = 1 / 16.0, b = 15 / 16.0;
      side.painter.face(at, new double[]{b, 1, a}, new double[]{a, 1, a}, new double[]{b, 0, a}, whole, 0, side.surface, null, lit, true);
      side.painter.face(at, new double[]{a, 1, a}, new double[]{a, 1, b}, new double[]{a, 0, a}, whole, 0, side.surface, null, lit, true);
      side.painter.face(at, new double[]{b, 1, b}, new double[]{b, 1, a}, new double[]{b, 0, b}, whole, 0, side.surface, null, lit, true);
      side.painter.face(at, new double[]{a, 1, b}, new double[]{b, 1, b}, new double[]{a, 0, b}, whole, 0, side.surface, null, lit, true);
   }

   private static void golem(Painter painter, Space at, boolean lit, GameModels game, String texture) throws IOException {
      Surface surface = game.surface(texture, false);
      if (surface == null) {
         return;
      }
      OwnForms golem = new OwnForms(painter, lit, surface, null);
      Space body = at.then(Space.turn('z', 180)).then(move(0, -5, 0)), head = body.then(move(0, -6, 0));
      golem.box(body, 0, 15, -4, -6, -3, 8, 6, 6, 0);
      golem.box(head, 0, 0, -4, -5, -5, 8, 5, 10, 0);
      golem.box(head, 56, 0, -1, -2, -6, 2, 3, 2, 0);
      golem.box(head, 37, 8, -1, -9, -1, 2, 4, 2, 0);
      golem.box(head, 37, 0, -2, -13, -2, 4, 4, 4, 0);
      golem.box(body.then(move(-4, -6, 0)), 36, 16, -3, -1, -2, 3, 10, 4, 0);
      golem.box(body.then(move(4, -6, 0)), 50, 16, 0, -1, -2, 3, 10, 4, 0);
      golem.box(body, 0, 27, -4, 0, -2, 4, 5, 4, 0);
      golem.box(body, 16, 27, 0, 0, -2, 4, 5, 4, 0);
   }

   private static Space move(double x, double y, double z) {
      return Space.move(x / 16, y / 16, z / 16);
   }

   /** A box of this width, height and depth, its picture folded around it: top and bottom in the first row, the four sides below. */
   private void box(Space at, double u, double v, double x, double y, double z, double w, double h, double d, double grow) {
      double a = (x - grow) / 16, b = (y - grow) / 16, c = (z - grow) / 16, e = (x + w + grow) / 16, f = (y + h + grow) / 16, g = (z + d + grow) / 16;
      double u1 = u + d, u2 = u1 + w, v1 = v + d, v2 = v1 + h;
      this.side(at, a, b, g, e, b, g, a, b, c, u1, v, u2, v1);
      this.side(at, a, f, c, e, f, c, a, f, g, u2, v1, u2 + w, v);
      this.side(at, a, b, g, a, b, c, a, f, g, u, v1, u1, v2);
      this.side(at, a, b, c, e, b, c, a, f, c, u1, v1, u2, v2);
      this.side(at, e, b, c, e, b, g, e, f, c, u2, v1, u2 + d, v2);
      this.side(at, e, b, g, a, b, g, e, f, g, u2 + d, v1, u2 + d + w, v2);
   }

   private void side(Space at, double x, double y, double z, double rx, double ry, double rz, double dx, double dy, double dz, double u0, double v0, double u1, double v1) {
      if (u0 == u1 || v0 == v1) {
         return;
      }
      double wide = this.surface.width(), high = this.surface.height();
      this.painter.face(at, new double[]{x, y, z}, new double[]{rx, ry, rz}, new double[]{dx, dy, dz}, new double[]{u0 / wide, v0 / high, u1 / wide, v1 / high}, 0, this.surface, this.tint, this.lit, true);
   }
}
