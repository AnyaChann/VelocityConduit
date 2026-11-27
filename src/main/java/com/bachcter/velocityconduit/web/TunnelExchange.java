package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpPrincipal;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;

/**
 * M26: one request that came through a relay channel, handed to the same {@code handleApi} / {@code handleStatic} as a
 * request on the local listener. It records the response instead of writing it to a socket.
 *
 * <p>{@link WebServer} lets it through the Host and Origin checks (they guard a listening socket against DNS rebinding
 * and other pages; a tunnel request has neither, and its frame was authenticated by the channel key) and keys its rate
 * limits by {@link #client()}. Cookie and CSRF checks apply as usual.
 */
final class TunnelExchange extends HttpExchange {
   private final String method;
   private final URI uri;
   private final Headers requestHeaders = new Headers();
   private final Headers responseHeaders = new Headers();
   private final String client;
   private final Map<String, Object> attributes = new HashMap<>();
   private InputStream requestBody;
   private final ByteArrayOutputStream responseBody = new ByteArrayOutputStream();
   private OutputStream responseStream = this.responseBody;
   private int status = -1;

   TunnelExchange(String method, String path, Map<String, String> headers, byte[] body, String client) {
      this.method = method;
      this.uri = URI.create(path);
      if (headers != null) {
         headers.forEach((name, value) -> {
            if (name != null && value != null) {
               this.requestHeaders.set(name, value);
            }
         });
      }
      this.requestBody = new ByteArrayInputStream(body == null ? new byte[0] : body);
      this.client = client;
   }

   /** The relay's id of the browser tab that sent this request. */
   String client() {
      return this.client;
   }

   /** The status code, or -1 when no response was sent. */
   int status() {
      return this.status;
   }

   byte[] responseBytes() {
      return this.responseBody.toByteArray();
   }

   @Override
   public Headers getRequestHeaders() {
      return this.requestHeaders;
   }

   @Override
   public Headers getResponseHeaders() {
      return this.responseHeaders;
   }

   @Override
   public URI getRequestURI() {
      return this.uri;
   }

   @Override
   public String getRequestMethod() {
      return this.method;
   }

   @Override
   public HttpContext getHttpContext() {
      return null;
   }

   @Override
   public void close() {
      // Nothing to release: the response stays in memory until the tunnel sends it.
   }

   @Override
   public InputStream getRequestBody() {
      return this.requestBody;
   }

   @Override
   public OutputStream getResponseBody() {
      return this.responseStream;
   }

   @Override
   public void sendResponseHeaders(int code, long length) {
      this.status = code;
   }

   @Override
   public InetSocketAddress getRemoteAddress() {
      return null;
   }

   @Override
   public int getResponseCode() {
      return this.status;
   }

   @Override
   public InetSocketAddress getLocalAddress() {
      return null;
   }

   @Override
   public String getProtocol() {
      return "HTTP/1.1";
   }

   @Override
   public Object getAttribute(String name) {
      return this.attributes.get(name);
   }

   @Override
   public void setAttribute(String name, Object value) {
      this.attributes.put(name, value);
   }

   @Override
   public void setStreams(InputStream in, OutputStream out) {
      if (in != null) {
         this.requestBody = in;
      }
      if (out != null) {
         this.responseStream = out;
      }
   }

   @Override
   public HttpPrincipal getPrincipal() {
      return null;
   }
}
