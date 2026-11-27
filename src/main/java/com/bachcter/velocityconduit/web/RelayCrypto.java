package com.bachcter.velocityconduit.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * M26: the end-to-end encryption of a relay channel. AES-256-GCM with a fresh 12-byte IV per frame; the associated data
 * names the protocol, the channel and the direction, so a frame cannot be replayed into another channel or reflected
 * back the way it came. The key is made here and only ever leaves in the link's #fragment, which a browser never sends
 * to the relay.
 */
public final class RelayCrypto {
   /** Browser to plugin. */
   public static final String TO_HOST = "c2h";
   /** Plugin to browser. */
   public static final String TO_CLIENT = "h2c";
   static final int IV_BYTES = 12;
   static final int TAG_BITS = 128;
   private static final SecureRandom RANDOM = new SecureRandom();

   private final SecretKeySpec key;
   private final String channel;

   public RelayCrypto(byte[] key, String channel) {
      if (key == null || key.length != 32) {
         throw new IllegalArgumentException("a relay key has 32 bytes");
      }
      this.key = new SecretKeySpec(key.clone(), "AES");
      this.channel = channel;
   }

   /** 32 random bytes. */
   public static byte[] newKey() {
      return randomBytes(32);
   }

   /** A random URL-safe id of {@code bytes} random bytes (channel ids, host tokens). */
   public static String newId(int bytes) {
      return base64Url(randomBytes(bytes));
   }

   static byte[] randomBytes(int count) {
      byte[] out = new byte[count];
      RANDOM.nextBytes(out);
      return out;
   }

   public static String base64Url(byte[] bytes) {
      return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
   }

   /** {@code [iv:12][ciphertext+tag]}. */
   public byte[] seal(byte[] plaintext, String direction) {
      byte[] iv = randomBytes(IV_BYTES);
      try {
         Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
         cipher.init(Cipher.ENCRYPT_MODE, this.key, new GCMParameterSpec(TAG_BITS, iv));
         cipher.updateAAD(this.aad(direction));
         byte[] sealed = cipher.doFinal(plaintext);
         byte[] out = new byte[IV_BYTES + sealed.length];
         System.arraycopy(iv, 0, out, 0, IV_BYTES);
         System.arraycopy(sealed, 0, out, IV_BYTES, sealed.length);
         return out;
      } catch (GeneralSecurityException e) {
         throw new IllegalStateException("AES-GCM is not available", e);
      }
   }

   /** The plaintext, or null when the frame was not sealed with this key, channel and direction, or was altered. */
   public byte[] open(byte[] frame, int offset, int length, String direction) {
      if (frame == null || length < IV_BYTES + TAG_BITS / 8) {
         return null;
      }
      try {
         Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
         cipher.init(Cipher.DECRYPT_MODE, this.key, new GCMParameterSpec(TAG_BITS, frame, offset, IV_BYTES));
         cipher.updateAAD(this.aad(direction));
         return cipher.doFinal(frame, offset + IV_BYTES, length - IV_BYTES);
      } catch (GeneralSecurityException e) {
         return null;
      }
   }

   private byte[] aad(String direction) {
      return ("vc-relay/1|" + this.channel + "|" + direction).getBytes(StandardCharsets.UTF_8);
   }
}
