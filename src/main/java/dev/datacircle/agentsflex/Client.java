package dev.datacircle.agentsflex;

import com.alibaba.fastjson2.JSON;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Calls the API: one GET, its JSON decoded, a 429 waited for once. */
final class Client {

  /** An answer of 4xx: the API's own words, given back as the tool's result. */
  static final class ApiError extends Exception {
    final int status;

    ApiError(int status, String message) {
      super(message);
      this.status = status;
    }
  }

  private final String base;
  private final int timeoutMillis;

  Client(String base, Duration timeout) {
    this.base = base.replaceAll("/+$", "");
    this.timeoutMillis = (int) Math.min(Integer.MAX_VALUE, timeout.toMillis());
  }

  /** Calls one path with its query, the pairs whose value is null left out. */
  Object get(String path, Map<String, Object> query) throws ApiError, IOException, InterruptedException {
    StringBuilder url = new StringBuilder(base).append(path);
    char sep = '?';
    for (Map.Entry<String, Object> e : query.entrySet()) {
      if (e.getValue() == null) {
        continue;
      }
      url.append(sep).append(e.getKey()).append('=')
          .append(URLEncoder.encode(String.valueOf(e.getValue()), "UTF-8").replace("+", "%20"));
      sep = '&';
    }
    for (int attempt = 0; ; attempt++) {
      HttpURLConnection conn = (HttpURLConnection) new URL(url.toString()).openConnection();
      try {
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(timeoutMillis);
        conn.setReadTimeout(timeoutMillis);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", "agents-flex-datacircle/" + DatacircleTools.VERSION);
        int status = conn.getResponseCode();
        String body = read(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
        if (status == 429 && attempt == 0) {
          long wait = seconds(conn.getHeaderField("Retry-After"));
          Thread.sleep(Duration.ofSeconds(wait < 1 || wait > 60 ? 60 : wait).toMillis());
          continue;
        }
        if (status >= 400 && status < 500) {
          String message = null;
          try {
            Object parsed = JSON.parse(body);
            if (parsed instanceof Map && ((Map<?, ?>) parsed).get("error") instanceof String) {
              String s = (String) ((Map<?, ?>) parsed).get("error");
              message = s.isEmpty() ? null : s;
            }
          } catch (RuntimeException ignored) {
            // Not JSON: the status says it.
          }
          throw new ApiError(status, message != null ? message : "HTTP " + status);
        }
        if (status != 200) {
          throw new IOException("Datacircle's API answered HTTP " + status);
        }
        try {
          return JSON.parse(body);
        } catch (RuntimeException e) {
          throw new IOException("Datacircle's API gave no JSON", e);
        }
      } finally {
        conn.disconnect();
      }
    }
  }

  private static String read(InputStream in) throws IOException {
    if (in == null) {
      return "";
    }
    try (InputStream s = in) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      for (int n; (n = s.read(buf)) > 0; ) {
        out.write(buf, 0, n);
      }
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  private static long seconds(String header) {
    try {
      return header == null ? 60 : Long.parseLong(header.trim());
    } catch (NumberFormatException e) {
      return 60;
    }
  }

  /** A plan holds about 90 keys (its terms of use, its aggregators...): these choose a plan, the rest is on its page. */
  static final String[] PLAN_KEYS = {"api", "rank", "provider", "plan", "score", "perThousand",
      "notFoundPerThousand", "billing", "pay", "currency", "units", "unit", "strengths", "latencyMs", "page",
      "pricingPage", "docs"};

  static Map<String, Object> brief(Map<?, ?> item, String... keys) {
    Map<String, Object> kept = new LinkedHashMap<>();
    for (String k : keys) {
      Object v = item.get(k);
      if (v != null) {
        kept.put(k, v);
      }
    }
    return kept;
  }

  static List<Map<String, Object>> briefPlans(Object plans) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (Map<?, ?> p : maps(plans)) {
      out.add(brief(p, PLAN_KEYS));
    }
    return out;
  }

  static List<Map<?, ?>> maps(Object v) {
    List<Map<?, ?>> out = new ArrayList<>();
    if (v instanceof List) {
      for (Object item : (List<?>) v) {
        if (item instanceof Map) {
          out.add((Map<?, ?>) item);
        }
      }
    }
    return out;
  }

  /** The API's rule for a slug: the name in lowercase letters and digits, the rest a hyphen. */
  static String slugify(String s) {
    if (s == null) {
      return "";
    }
    String plain = Normalizer.normalize(s.trim().toLowerCase(), Normalizer.Form.NFKD);
    StringBuilder b = new StringBuilder();
    boolean dash = false;
    for (int i = 0; i < plain.length(); i++) {
      char c = plain.charAt(i);
      if (Character.getType(c) == Character.NON_SPACING_MARK) {
        continue;
      }
      if (c < 128 && Character.isLetterOrDigit(c)) {
        if (dash && b.length() > 0) {
          b.append('-');
        }
        dash = false;
        b.append(c);
      } else {
        dash = true;
      }
    }
    return b.toString();
  }

  static int clamp(int n, int low, int high) {
    return Math.max(low, Math.min(high, n));
  }
}
