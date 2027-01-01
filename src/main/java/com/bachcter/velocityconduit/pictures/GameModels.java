package com.bachcter.velocityconduit.pictures;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * What the files of the game say about its items, as a picture for each. An item names a model, a model its surfaces and the way it is
 * turned in a slot ({@code items/}, {@code models/} and {@code textures/} below {@code assets/minecraft/}). What the files leave to the
 * game itself (chests, heads, banners and the like) is in {@link OwnForms}.
 */
final class GameModels {
   private static final String ROOT = "assets/minecraft/";
   private static final int DEEP = 24;
   private static final int[] WHITE = {255, 255, 255};
   private static final Surface NONE = new Surface(1, 1, new int[1]);
   private final Function<String, byte[]> files;
   private final Map<String, Surface> surfaces = new HashMap<>();
   private final Map<String, JsonObject> models = new HashMap<>();
   private final Set<String> torn = new HashSet<>();
   private boolean missing;

   /** @param files the bytes of a file by its name in the game, null when there is none */
   GameModels(Function<String, byte[]> files) {
      this.files = files;
   }

   /** The dots of this item, or null when these files do not know it, leave it empty, or a part of it is missing or of a kind not known here. */
   int[] picture(String item) throws IOException {
      String name = item.startsWith("pottery_shard_") ? item.substring(14) + "_pottery_sherd" : item; // as 1.19.4 called them
      JsonObject file = this.json(ROOT + "items/" + name + ".json");
      if (file == null || !file.has("model")) {
         return null;
      }
      Painter painter = new Painter();
      this.missing = false;
      this.put(painter, file.getAsJsonObject("model"), Space.SAME, 0);
      if (this.missing || painter.empty()) {
         return null;
      }
      int[] dots = painter.paint();
      return Arrays.stream(dots).anyMatch(dot -> dot >>> 24 > 8) ? dots : null;
   }

   private void put(Painter painter, JsonObject part, Space around, int deep) throws IOException {
      if (part == null || deep > DEEP) {
         this.missing |= deep > DEEP;
         return;
      }
      Space here = part.has("transformation") ? around.then(space(part.get("transformation"))) : around;
      switch (name(part, "type")) {
         case "model" -> this.model(painter, name(part, "model"), here, part.getAsJsonArray("tints"));
         case "composite" -> {
            for (JsonElement one : part.getAsJsonArray("models")) {
               this.put(painter, one.getAsJsonObject(), here, deep + 1);
            }
         }
         case "condition" -> this.put(painter, part.getAsJsonObject("on_false"), here, deep + 1);
         case "select" -> this.put(painter, chosen(part), here, deep + 1);
         case "range_dispatch" -> {
            JsonObject found = part.getAsJsonObject("fallback");
            double best = Double.NEGATIVE_INFINITY;
            for (JsonElement one : part.getAsJsonArray("entries")) { // all of them measure something that is 0 in a slot
               double from = one.getAsJsonObject().get("threshold").getAsDouble();
               if (from <= 0 && from > best) {
                  best = from;
                  found = one.getAsJsonObject().getAsJsonObject("model");
               }
            }
            this.put(painter, found, here, deep + 1);
         }
         case "special" -> {
            JsonObject base = this.model(name(part, "base"));
            OwnForms.put(painter, part.getAsJsonObject("model"), this.view(base).then(here), !"front".equals(name(base, "gui_light")), this);
         }
         case "empty", "bundle/selected_item" -> {
            // nothing to see in a slot
         }
         default -> this.missing = true; // a kind of a game to come
      }
   }

   /** What a slot shows, in the world above, on an ordinary day. */
   private static JsonObject chosen(JsonObject part) {
      JsonArray cases = part.getAsJsonArray("cases");
      for (JsonElement one : cases) {
         JsonElement when = one.getAsJsonObject().get("when");
         for (JsonElement word : when.isJsonArray() ? when.getAsJsonArray() : List.of(when)) {
            if (word.isJsonPrimitive() && (word.getAsString().equals("gui") || word.getAsString().endsWith("overworld"))) {
               return one.getAsJsonObject().getAsJsonObject("model");
            }
         }
      }
      return part.has("fallback") ? part.getAsJsonObject("fallback") : cases.isEmpty() ? null : cases.get(0).getAsJsonObject().getAsJsonObject("model");
   }

   private void model(Painter painter, String name, Space around, JsonArray tints) throws IOException {
      JsonObject model = this.model(name);
      Space view = this.view(model).then(around);
      if (!model.has("elements")) {
         for (int layer = 0; layer < 8; layer++) {
            Surface surface = this.named(model, "layer" + layer);
            if (surface != null) { // one over the other, each a little nearer
               double near = .5 + layer / 1000.0;
               painter.face(view, new double[]{0, 1, near}, new double[]{1, 1, near}, new double[]{0, 0, near}, new double[]{0, 0, 1, 1}, 0, surface, this.tint(tints, layer), false, false);
            }
         }
         return;
      }
      boolean lit = !"front".equals(name(model, "gui_light"));
      for (JsonElement one : model.getAsJsonArray("elements")) {
         this.element(painter, one.getAsJsonObject(), model, view, tints, lit);
      }
   }

   private void element(Painter painter, JsonObject element, JsonObject model, Space view, JsonArray tints, boolean lit) throws IOException {
      double[] a = numbers(element.get("from"), 3), b = numbers(element.get("to"), 3);
      Space place = element.has("rotation") ? view.then(turned(element.getAsJsonObject("rotation"))) : view;
      boolean shade = lit && (!element.has("shade") || element.get("shade").getAsBoolean());
      JsonObject faces = element.getAsJsonObject("faces");
      for (String side : faces == null ? List.<String>of() : faces.keySet()) {
         JsonObject face = faces.getAsJsonObject(side);
         Surface surface = this.named(model, face.get("texture").getAsString());
         double[][] at = corners(side, a, b);
         if (surface == null || at == null) {
            this.missing = true;
            continue;
         }
         double[] cut = face.has("uv") ? numbers(face.get("uv"), 4) : at[3];
         for (double[] corner : at) {
            for (int axis = 0; axis < corner.length; axis++) {
               corner[axis] /= 16;
            }
         }
         if (cut != at[3]) {
            for (int edge = 0; edge < 4; edge++) {
               cut[edge] /= 16;
            }
         }
         int turns = face.has("rotation") ? Math.floorMod(face.get("rotation").getAsInt() / 90, 4) : 0;
         painter.face(place, at[0], at[1], at[2], cut, turns, surface, face.has("tintindex") ? this.tint(tints, face.get("tintindex").getAsInt()) : null, shade, false);
      }
   }

   /** Where the picture of a side begins, where its first row and its first column end, and the part of the picture it shows by itself. */
   private static double[][] corners(String side, double[] a, double[] b) {
      return switch (side) {
         case "up" -> new double[][]{{a[0], b[1], a[2]}, {b[0], b[1], a[2]}, {a[0], b[1], b[2]}, {a[0], a[2], b[0], b[2]}};
         case "down" -> new double[][]{{a[0], a[1], b[2]}, {b[0], a[1], b[2]}, {a[0], a[1], a[2]}, {a[0], 16 - b[2], b[0], 16 - a[2]}};
         case "north" -> new double[][]{{b[0], b[1], a[2]}, {a[0], b[1], a[2]}, {b[0], a[1], a[2]}, {16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]}};
         case "south" -> new double[][]{{a[0], b[1], b[2]}, {b[0], b[1], b[2]}, {a[0], a[1], b[2]}, {a[0], 16 - b[1], b[0], 16 - a[1]}};
         case "west" -> new double[][]{{a[0], b[1], a[2]}, {a[0], b[1], b[2]}, {a[0], a[1], a[2]}, {a[2], 16 - b[1], b[2], 16 - a[1]}};
         case "east" -> new double[][]{{b[0], b[1], b[2]}, {b[0], b[1], a[2]}, {b[0], a[1], b[2]}, {16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]}};
         default -> null;
      };
   }

   private static Space turned(JsonObject rotation) {
      double[] o = numbers(rotation.get("origin"), 3);
      Space turn = Space.SAME;
      double[] size = {1, 1, 1};
      if (rotation.has("axis")) {
         char axis = rotation.get("axis").getAsString().charAt(0);
         double angle = rotation.get("angle").getAsDouble();
         turn = Space.turn(axis, angle);
         if (rotation.has("rescale") && rotation.get("rescale").getAsBoolean()) {
            double more = 1 / Math.max(.1, Math.abs(Math.cos(Math.toRadians(angle))));
            size = new double[]{axis == 'x' ? 1 : more, axis == 'y' ? 1 : more, axis == 'z' ? 1 : more};
         }
      } else {
         turn = Space.turn('z', number(rotation, "z")).then(Space.turn('y', number(rotation, "y"))).then(Space.turn('x', number(rotation, "x")));
      }
      return Space.move(o[0] / 16, o[1] / 16, o[2] / 16).then(turn).then(Space.scale(size[0], size[1], size[2])).then(Space.move(-o[0] / 16, -o[1] / 16, -o[2] / 16));
   }

   /** How a model is turned in a slot. */
   private Space view(JsonObject model) {
      JsonObject display = model.getAsJsonObject("display"), slot = display == null ? null : display.getAsJsonObject("gui");
      if (slot == null) {
         return Space.SAME;
      }
      double[] turn = slot.has("rotation") ? numbers(slot.get("rotation"), 3) : new double[3], move = slot.has("translation") ? numbers(slot.get("translation"), 3) : new double[3];
      double[] size = slot.has("scale") ? numbers(slot.get("scale"), 3) : new double[]{1, 1, 1};
      return Space.move(.5 + move[0] / 16, .5 + move[1] / 16, .5 + move[2] / 16).then(Space.turn('x', turn[0])).then(Space.turn('y', turn[1])).then(Space.turn('z', turn[2]))
         .then(Space.scale(size[0], size[1], size[2])).then(Space.move(-.5, -.5, -.5));
   }

   private static Space space(JsonElement given) {
      JsonObject parts = given.getAsJsonObject();
      double[] move = numbers(parts.get("translation"), 3), size = numbers(parts.get("scale"), 3), left = numbers(parts.get("left_rotation"), 4), right = numbers(parts.get("right_rotation"), 4);
      return Space.move(move[0], move[1], move[2]).then(Space.turn(left[0], left[1], left[2], left[3])).then(Space.scale(size[0], size[1], size[2])).then(Space.turn(right[0], right[1], right[2], right[3]));
   }

   /** A model with everything it takes from those it is made after. */
   private JsonObject model(String name) throws IOException {
      JsonObject known = this.models.get(name);
      if (known != null) {
         this.missing |= this.torn.contains(name);
         return known;
      }
      List<JsonObject> line = new ArrayList<>();
      for (String next = name; next != null && line.size() < DEEP; ) {
         JsonObject file = this.json(ROOT + "models/" + next + ".json");
         if (file == null) {
            if (!next.startsWith("builtin/")) {
               this.torn.add(name);
               this.missing = true;
            }
            break;
         }
         line.add(file);
         next = file.has("parent") ? name(file, "parent") : null;
      }
      JsonObject whole = new JsonObject();
      for (int at = line.size() - 1; at >= 0; at--) {
         JsonObject file = line.get(at);
         for (String key : List.of("textures", "display")) {
            if (file.has(key)) {
               JsonObject mixed = whole.has(key) ? whole.getAsJsonObject(key) : new JsonObject();
               file.getAsJsonObject(key).entrySet().forEach(entry -> mixed.add(entry.getKey(), entry.getValue()));
               whole.add(key, mixed);
            }
         }
         for (String key : List.of("elements", "gui_light")) {
            if (file.has(key)) {
               whole.add(key, file.get(key));
            }
         }
      }
      this.models.put(name, whole);
      return whole;
   }

   /** The surface a model calls by this name, through any number of other names. */
   private Surface named(JsonObject model, String name) throws IOException {
      JsonObject names = model.getAsJsonObject("textures");
      String key = name.startsWith("#") ? name.substring(1) : name;
      for (int step = 0; names != null && step < DEEP; step++) {
         JsonElement value = names.get(key);
         if (value != null && value.isJsonObject()) {
            value = value.getAsJsonObject().get("sprite");
         }
         if (value == null) {
            return null;
         }
         String text = value.getAsString();
         if (!text.startsWith("#")) {
            return this.surface("textures/" + plain(text) + ".png", true);
         }
         key = text.substring(1);
      }
      return null;
   }

   /** @param first of a picture higher than wide (one that moves) only the first square */
   Surface surface(String path, boolean first) throws IOException {
      Surface known = this.surfaces.get(path);
      if (known == null) {
         byte[] bytes = this.files.apply(ROOT + path);
         Surface read = bytes == null ? null : Png.read(bytes, first);
         known = read == null ? NONE : read;
         this.surfaces.put(path, known);
      }
      if (known == NONE) {
         this.missing = true;
         return null;
      }
      return known;
   }

   boolean has(String path) {
      return this.files.apply(ROOT + path) != null;
   }

   /** The form of an item is not known here. */
   void unknown() {
      this.missing = true;
   }

   private int[] tint(JsonArray tints, int at) throws IOException {
      if (tints == null || at < 0 || at >= tints.size()) {
         return null;
      }
      JsonObject tint = tints.get(at).getAsJsonObject();
      if (name(tint, "type").equals("grass")) {
         Surface map = this.surface("textures/colormap/grass.png", false);
         double warm = Math.max(0, Math.min(1, number(tint, "temperature"))), wet = Math.max(0, Math.min(1, number(tint, "downfall"))) * warm;
         return map == null ? null : rgb(map.at((1 - warm) * 255 / 256, (1 - wet) * 255 / 256));
      }
      JsonElement value = tint.has("value") ? tint.get("value") : tint.get("default");
      if (value == null) {
         return WHITE;
      }
      if (value.isJsonArray()) {
         double[] parts = numbers(value, 3);
         return new int[]{(int)(parts[0] * 255), (int)(parts[1] * 255), (int)(parts[2] * 255)};
      }
      return rgb(value.getAsInt());
   }

   static int[] rgb(int colour) {
      return new int[]{colour >> 16 & 255, colour >> 8 & 255, colour & 255};
   }

   private JsonObject json(String path) {
      byte[] bytes = this.files.apply(path);
      return bytes == null ? null : JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
   }

   static String name(JsonObject object, String key) {
      return object.has(key) && object.get(key).isJsonPrimitive() ? plain(object.get(key).getAsString()) : "";
   }

   static String plain(String name) {
      return name.startsWith("minecraft:") ? name.substring(10) : name;
   }

   private static double number(JsonObject object, String key) {
      return object.has(key) ? object.get(key).getAsDouble() : 0;
   }

   private static double[] numbers(JsonElement list, int many) {
      double[] out = new double[many];
      JsonArray from = list.getAsJsonArray();
      for (int at = 0; at < many; at++) {
         out[at] = from.get(at).getAsDouble();
      }
      return out;
   }
}
