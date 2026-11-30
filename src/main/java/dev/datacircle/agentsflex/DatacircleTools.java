package dev.datacircle.agentsflex;

import com.agentsflex.core.model.chat.tool.Parameter;
import com.agentsflex.core.model.chat.tool.Tool;
import com.agentsflex.core.model.chat.tool.ToolScanner;
import com.agentsflex.core.model.chat.tool.annotation.ToolDef;
import com.agentsflex.core.model.chat.tool.annotation.ToolParam;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Four Agents-Flex tools on Datacircle's open API: find the best GTM APIs.
 *
 * <p>The API needs no key: https://api.datacircle.dev/v1 (its spec: https://api.datacircle.dev/v1/openapi.json).
 * More at https://datacircle.dev
 *
 * <p>Each tool gives back a map. When the API gives no data, like for a slug it doesn't know, or can't be reached,
 * the map is {@code {"error": "..."}} with the API's own words, so the model can call again.
 */
public final class DatacircleTools {

  /** The API's address. */
  public static final String BASE_URL = "https://api.datacircle.dev/v1";

  /** This library's version, sent in each call's User-Agent. */
  public static final String VERSION = "0.1.0";

  private static final List<String> SORTS = Arrays.asList("score", "provider", "price");

  private static final String[] METHODS = {"listApis", "bestPlans", "searchPlans", "provider"};

  private final Client client;

  /** Tools that call {@link #BASE_URL}, each call given 30 seconds. */
  public DatacircleTools() {
    this(BASE_URL);
  }

  /** Tools that call this address, each call given 30 seconds. */
  public DatacircleTools(String baseUrl) {
    this(baseUrl, Duration.ofSeconds(30));
  }

  /** Tools that call this address, each call given this long to connect and this long to read. */
  public DatacircleTools(String baseUrl, Duration timeout) {
    this.client = new Client(baseUrl, timeout);
  }

  /** The four tools, on BASE_URL, for a Prompt's or an Agent's tools. */
  public static List<Tool> all() {
    return new DatacircleTools().tools();
  }

  /**
   * The four tools on this instance's address, or only those whose method names are given (listApis, bestPlans,
   * searchPlans, provider), in that order.
   */
  public List<Tool> tools(String... methodNames) {
    List<Tool> out = new ArrayList<>();
    // One scan a method: reflection gives methods in no set order.
    for (String name : methodNames.length == 0 ? METHODS : methodNames) {
      out.addAll(ToolScanner.scan(this, name));
    }
    // The scanner of recent Agents-Flex versions (2.2.7, 2.3.2) leaves out @ToolParam's enums, which 2.0.0 kept:
    // sort's three values, given back.
    for (Tool tool : out) {
      for (Parameter p : tool.getParameters()) {
        if ("sort".equals(p.getName()) && (p.getEnums() == null || p.getEnums().length == 0)) {
          p.setEnums(SORTS.toArray(new String[0]));
        }
      }
    }
    return out;
  }

  @ToolDef(
      name = "datacircle_list_apis",
      description = "Lists the GTM APIs on Datacircle's sheet (https://datacircle.dev), with each API's slug, how many"
          + " plans and providers it has and its best plan. Call it first to find an API's slug.")
  public Map<String, Object> listApis(
      @ToolParam(name = "query", description = "Words of the API's name or slug, like email or linkedin profile: the"
          + " APIs that hold the most of them come first. The sheet's order when left out")
          String query,
      @ToolParam(name = "limit", description = "How many APIs to give, 1 to 200. 20 when left out")
          Integer limit) {
    Object apis;
    try {
      apis = client.get("/apis", Collections.<String, Object>emptyMap());
    } catch (Exception e) {
      return error(e);
    }
    String[] words = blank(query) ? new String[0]
        : query.toLowerCase(Locale.ROOT).replace('-', ' ').trim().split("\\s+");
    List<Map<String, Object>> found = new ArrayList<>();
    final List<Integer> matches = new ArrayList<>();
    for (Map<?, ?> api : Client.maps(apis)) {
      String name = (text(api.get("api")) + " " + text(api.get("slug")).replace('-', ' ')).toLowerCase(Locale.ROOT);
      int matched = 0;
      for (String w : words) {
        if (name.contains(w)) {
          matched++;
        }
      }
      if (matched > 0 || words.length == 0) {
        found.add(Client.brief(api, "api", "slug", "plans", "providers", "best", "bestPage", "sheetPage"));
        matches.add(matched);
      }
    }
    // The most words matched first, the sheet's order within each (List.sort is stable).
    List<Integer> order = new ArrayList<>();
    for (int i = 0; i < found.size(); i++) {
      order.add(i);
    }
    order.sort(Comparator.comparing((Integer i) -> -matches.get(i)));
    int n = limit == null || limit <= 0 ? 20 : Client.clamp(limit, 1, 200);
    List<Map<String, Object>> out = new ArrayList<>();
    for (int i = 0; i < order.size() && i < n; i++) {
      out.add(found.get(order.get(i)));
    }
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("total", found.size());
    answer.put("apis", out);
    return answer;
  }

  @ToolDef(
      name = "datacircle_best_plans",
      description = "Gives an API's plans best first by their score out of 100 on Datacircle's benchmark"
          + " (https://datacircle.dev), each with its rank, provider, plan, $ per 1,000 calls and its page. perThousand"
          + " is a plan's price of 1,000 items in dollars, pay the plan's whole price in its currency.")
  public Map<String, Object> bestPlans(
      @ToolParam(name = "slug", required = true, description = "The API's slug, like email-finder or"
          + " linkedin-profile, as datacircle_list_apis gives it")
          String slug,
      @ToolParam(name = "limit", description = "How many plans to give, 1 to 50. 10 when left out")
          Integer limit) {
    String s = Client.slugify(slug);
    if (s.isEmpty()) {
      return error("Give an API's slug, like email-finder: datacircle_list_apis gives every slug");
    }
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("limit", limit == null || limit <= 0 ? null : Client.clamp(limit, 1, 50));
    try {
      Map<String, Object> answer = object(client.get("/apis/" + s + "/best", query));
      answer.put("plans", Client.briefPlans(answer.get("plans")));
      return answer;
    } catch (Exception e) {
      return error(e);
    }
  }

  @ToolDef(
      name = "datacircle_search_plans",
      description = "Searches every plan on Datacircle's sheet (https://datacircle.dev), or one API's, by provider or"
          + " plan name, sorted by score, provider or price. Gives how many were found and up to limit of them."
          + " perThousand is a plan's price of 1,000 items in dollars, pay the plan's whole price in its currency.")
  public Map<String, Object> searchPlans(
      @ToolParam(name = "api", description = "Only this API's plans: its name or slug, like email-finder. A"
          + " provider's name goes in query, never here. Every API when left out")
          String api,
      @ToolParam(name = "query", description = "Words that must all appear in the provider's or plan's name, like"
          + " bright data")
          String query,
      @ToolParam(name = "sort", enums = {"score", "provider", "price"}, description = "score (best first, the"
          + " default), provider (A to Z) or price ($ per 1,000, lowest first)")
          String sort,
      @ToolParam(name = "limit", description = "How many plans to give, 1 to 50. 10 when left out")
          Integer limit,
      @ToolParam(name = "offset", description = "How many found plans to skip first. 0 when left out")
          Integer offset) {
    try {
      Map<String, Object> answer;
      try {
        answer = search(api, query, sort, limit, offset);
      } catch (Client.ApiError e) {
        if (e.status != 400 || !e.getMessage().contains("api must be") || !blank(query)) {
          throw e;
        }
        // A provider's name sent as the API: the plans whose provider or plan name holds it.
        answer = search(null, api, sort, limit, offset);
        answer.put("note", "No API is named \"" + api.trim()
            + "\": these are the plans whose provider or plan name holds it.");
      }
      answer.put("plans", Client.briefPlans(answer.get("plans")));
      return answer;
    } catch (Exception e) {
      return error(e);
    }
  }

  private Map<String, Object> search(String api, String query, String sort, Integer limit, Integer offset)
      throws Client.ApiError, IOException, InterruptedException {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("api", blank(api) ? null : api.trim());
    q.put("query", blank(query) ? null : query.trim());
    q.put("sort", SORTS.contains(sort) ? sort : null);
    q.put("limit", limit == null || limit <= 0 ? null : Client.clamp(limit, 1, 50));
    q.put("offset", offset == null || offset <= 0 ? null : offset);
    return object(client.get("/plans", q));
  }

  @ToolDef(
      name = "datacircle_provider",
      description = "Gives each API one provider sells and its rank on each on Datacircle's benchmark"
          + " (https://datacircle.dev), with its best plan there, its best rank first. total is how many APIs it"
          + " sells, ranked on how many of them it has a rank.")
  public Map<String, Object> provider(
      @ToolParam(name = "slug", required = true, description = "The provider's slug, like bright-data, or its name,"
          + " like Bright Data: the name is made a slug")
          String slug) {
    String s = Client.slugify(slug);
    if (s.isEmpty()) {
      return error("Give a provider's slug or name, like bright-data or Bright Data");
    }
    Map<String, Object> answer;
    try {
      answer = object(client.get("/providers/" + s, Collections.<String, Object>emptyMap()));
    } catch (Exception e) {
      return error(e);
    }
    List<Map<String, Object>> apis = new ArrayList<>();
    for (Map<?, ?> entry : Client.maps(answer.get("apis"))) {
      List<Map<?, ?>> plans = Client.maps(entry.get("plans"));
      Map<String, Object> kept = Client.brief(entry, "api", "slug", "rank", "bestPage");
      kept.put("plans", plans.size());
      Map<?, ?> best = bestPlan(plans);
      if (best != null) {
        kept.put("best", Client.brief(best, "plan", "score", "perThousand", "page"));
      }
      apis.add(kept);
    }
    // Its best rank first, the APIs where it has none last, in the API's order.
    apis.sort(Comparator.comparingDouble(a -> rank(a) == null ? Double.MAX_VALUE : rank(a)));
    int ranked = 0;
    for (Map<String, Object> a : apis) {
      if (rank(a) != null) {
        ranked++;
      }
    }
    answer.put("apis", apis);
    answer.put("total", apis.size());
    answer.put("ranked", ranked);
    return answer;
  }

  /** A provider's best plan on an API: its lowest rank, a plan with no rank having none. */
  private static Map<?, ?> bestPlan(List<Map<?, ?>> plans) {
    Map<?, ?> best = null;
    for (Map<?, ?> p : plans) {
      Double r = rank(p);
      if (r != null && (best == null || r < rank(best))) {
        best = p;
      }
    }
    return best == null && !plans.isEmpty() ? plans.get(0) : best;
  }

  private static Double rank(Map<?, ?> m) {
    Object r = m.get("rank");
    return r instanceof Number ? ((Number) r).doubleValue() : null;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> object(Object v) throws IOException {
    if (v instanceof Map) {
      return new LinkedHashMap<>((Map<String, Object>) v);
    }
    throw new IOException("Datacircle's API gave no JSON object");
  }

  private static Map<String, Object> error(Exception e) {
    if (e instanceof InterruptedException) {
      Thread.currentThread().interrupt();
    }
    if (e instanceof Client.ApiError) {
      return error(e.getMessage());
    }
    return error("Datacircle's API could not be reached: " + e);
  }

  private static Map<String, Object> error(String message) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("error", message);
    return m;
  }

  private static boolean blank(String s) {
    return s == null || s.trim().isEmpty();
  }

  private static String text(Object v) {
    return v instanceof String ? (String) v : "";
  }
}
