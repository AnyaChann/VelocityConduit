package com.bachcter.velocityconduit.backend;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * M43d: how the proxy and VelocityConduit on a server behind write to each other. What the proxy says stands where a ping
 * of the server list has the address it was sent to, and the answer where that ping has the server's description, so no
 * port has to be opened and nobody has to be online.
 *
 * <p>Both know a secret: the one of modern forwarding, or one the server made ({@link ServerLines#pair}). Each begins with a
 * number nobody used before, and from the two and the secret comes a key for this session alone (HMAC-SHA256). All that
 * follows is sealed with it (AES-256-GCM), and carries a counter that only goes up: nobody else can read it, change it or
 * send it a second time.
 */
final class Wire {
   static final String MARK = "vc1";
   /** Proxy: a new session, please. */
   static final char HELLO = 'h';
   /** Server: here it is. */
   static final char SESSION = 's';
   /** Server: we do not have the same secret. */
   static final char OTHER_SECRET = 'x';
   /** Proxy: lines to run, and which answers have arrived. */
   static final char LINES = 'm';
   /** Server: what became of them. */
   static final char ANSWERS = 'a';
   /** Server: I do not know this session (any more); nothing of what came with it was taken. */
   static final char NO_SESSION = 'n';

   static final int FROM_PROXY = 1;
   static final int FROM_SERVER = 2;
   /** An address may have 32,767 characters; sealed and written in letters, this many bytes need about 27,000. */
   static final int MOST_LINES = 20_000;
   /** The answer to a ping may have 32,767 characters, with everything else that stands in it. */
   static final int MOST_ANSWERS = 16_000;

   private static final SecureRandom RANDOM = new SecureRandom();

   private Wire() {
   }

   static byte[] key(String secret) {
      return mac(secret.getBytes(StandardCharsets.UTF_8), "velocityconduit server command 1");
   }

   static byte[] mac(byte[] key, String purpose, byte[]... parts) {
      try {
         Mac mac = Mac.getInstance("HmacSHA256");
         mac.init(new SecretKeySpec(key, "HmacSHA256"));
         mac.update(purpose.getBytes(StandardCharsets.UTF_8));
         for (byte[] part : parts) {
            mac.update(part);
         }

         return mac.doFinal();
      } catch (GeneralSecurityException e) {
         throw new IllegalStateException(e); // every Java has it
      }
   }

   static byte[] random(int length) {
      byte[] bytes = new byte[length];
      RANDOM.nextBytes(bytes);
      return bytes;
   }

   static boolean same(byte[] a, byte[] b) {
      return MessageDigest.isEqual(a, b);
   }

   static byte[] seal(byte[] key, int from, long number, String text) throws GeneralSecurityException {
      return cipher(Cipher.ENCRYPT_MODE, key, from, number).doFinal(text.getBytes(StandardCharsets.UTF_8));
   }

   static String open(byte[] key, int from, long number, byte[] sealed) throws GeneralSecurityException {
      return new String(cipher(Cipher.DECRYPT_MODE, key, from, number).doFinal(sealed), StandardCharsets.UTF_8);
   }

   private static Cipher cipher(int mode, byte[] key, int from, long number) throws GeneralSecurityException {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(from).putLong(number).array()));
      return cipher;
   }

   static String write(char kind, byte[]... parts) {
      int length = Arrays.stream(parts).mapToInt(part -> part.length).sum();
      ByteBuffer all = ByteBuffer.allocate(length);
      for (byte[] part : parts) {
         all.put(part);
      }

      return MARK + kind + Base64.getUrlEncoder().withoutPadding().encodeToString(all.array());
   }

   /** What it is, or 0 when it is an ordinary address or description. */
   static char kind(String text) {
      return text != null && text.length() > MARK.length() && text.startsWith(MARK) ? text.charAt(MARK.length()) : 0;
   }

   /** Throws IllegalArgumentException when it is damaged. */
   static byte[] body(String text) {
      return Base64.getUrlDecoder().decode(text.substring(MARK.length() + 1));
   }

   static byte[] number(long number) {
      return ByteBuffer.allocate(8).putLong(number).array();
   }

   /** A text that fits between tabs and line ends. */
   static String flat(String text) {
      return text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
   }
}
