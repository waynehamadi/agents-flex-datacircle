package dev.datacircle.agentsflex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.agentsflex.core.message.ToolCall;
import com.agentsflex.core.model.chat.tool.Parameter;
import com.agentsflex.core.model.chat.tool.Tool;
import com.agentsflex.core.model.chat.tool.ToolExecutor;
import com.alibaba.fastjson2.JSON;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The tools on a local stand-in for the API, called as Agents-Flex calls them: a ToolCall's JSON arguments. */
class DatacircleToolsTest {

  private HttpServer server;
  private final List<String> calls = new ArrayList<>();
  private final AtomicInteger tooMany = new AtomicInteger();
  private DatacircleTools datacircle;
  private Map<String, Tool> tools;

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/v1/", exchange -> {
      String path = exchange.getRequestURI().getPath().substring(3);
      String query = exchange.getRequestURI().getRawQuery();
      calls.add(path + (query == null ? "" : "?" + query));
      int status = 200;
      String body;
      if (tooMany.getAndDecrement() > 0) {
        exchange.getResponseHeaders().set("Retry-After", "1");
        status = 429;
        body = "{\"error\": \"slow down\"}";
      } else if (path.equals("/apis")) {
        body = "[{\"api\": \"Employee email\", \"slug\": \"email-finder\", \"plans\": 9, \"providers\": 3,"
            + " \"best\": {\"provider\": \"A\"}, \"extra\": 1},"
            + " {\"api\": \"Email validation\", \"slug\": \"email-verification\", \"plans\": 5, \"providers\": 2},"
            + " {\"api\": \"Employee profile\", \"slug\": \"linkedin-profile\", \"plans\": 7, \"providers\": 4}]";
      } else if (path.equals("/apis/email-finder/best")) {
        body = "{\"api\": \"Employee email\", \"slug\": \"email-finder\", \"total\": 9, \"plans\": [{\"rank\": 1,"
            + " \"provider\": \"A\", \"plan\": \"Pro\", \"score\": 80.5, \"perThousand\": 2.5, \"aggregators\": []}]}";
      } else if (path.startsWith("/apis/")) {
        status = 404;
        body = "{\"error\": \"no API has the slug nope\", \"slugs\": [\"email-finder\"]}";
      } else if (path.equals("/plans") && query != null && query.contains("api=Bright%20Data")) {
        status = 400;
        body = "{\"error\": \"api must be one of: Employee email\"}";
      } else if (path.equals("/plans")) {
        body = "{\"total\": 1, \"offset\": 0, \"plans\": [{\"provider\": \"Bright Data\", \"plan\": \"Go\","
            + " \"pitch\": \"long\"}]}";
      } else if (path.equals("/providers/bright-data")) {
        body = "{\"provider\": \"Bright Data\", \"slug\": \"bright-data\", \"apis\": ["
            + "{\"api\": \"X\", \"slug\": \"x\", \"plans\": [{\"plan\": \"p\"}]},"
            + "{\"api\": \"Y\", \"slug\": \"y\", \"rank\": 7, \"plans\": [{\"plan\": \"a\", \"rank\": 9},"
            + " {\"plan\": \"b\", \"rank\": 7, \"score\": 60}]},"
            + "{\"api\": \"Z\", \"slug\": \"z\", \"rank\": 2, \"plans\": [{\"plan\": \"c\", \"rank\": 2}]}]}";
      } else {
        status = 404;
        body = "{\"error\": \"no provider has the slug " + path.substring(path.lastIndexOf('/') + 1) + "\"}";
      }
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    });
    server.start();
    datacircle = new DatacircleTools("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
    tools = byName(datacircle.tools());
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  private static Map<String, Tool> byName(List<Tool> list) {
    Map<String, Tool> m = new LinkedHashMap<>();
    for (Tool t : list) {
      m.put(t.getName(), t);
    }
    return m;
  }

  /** As a chat model's tool call runs: its arguments a JSON string, through the ToolExecutor's interceptors. */
  @SuppressWarnings("unchecked")
  private Map<String, Object> run(String name, Object... pairs) {
    Map<String, Object> args = new HashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      args.put((String) pairs[i], pairs[i + 1]);
    }
    Object out = new ToolExecutor(tools.get(name), new ToolCall("call_1", name, JSON.toJSONString(args))).execute();
    return (Map<String, Object>) out;
  }

  private static Map<String, Object> map(Object... pairs) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      m.put((String) pairs[i], pairs[i + 1]);
    }
    return m;
  }

  @Test
  void declaresFourTools() {
    assertEquals(Arrays.asList("datacircle_list_apis", "datacircle_best_plans", "datacircle_search_plans",
        "datacircle_provider"), new ArrayList<>(tools.keySet()));
    for (Tool t : tools.values()) {
      assertTrue(t.getDescription().contains("https://datacircle.dev"));
    }
    Parameter[] best = tools.get("datacircle_best_plans").getParameters();
    assertEquals("slug", best[0].getName());
    assertTrue(best[0].isRequired());
    assertEquals("integer", best[1].getType());
    assertFalse(best[1].isRequired());
    List<String> names = new ArrayList<>();
    for (Parameter p : tools.get("datacircle_search_plans").getParameters()) {
      names.add(p.getName());
      assertFalse(p.isRequired());
    }
    assertEquals(Arrays.asList("api", "query", "sort", "limit", "offset"), names);
    assertEquals(Arrays.asList("score", "provider", "price"),
        Arrays.asList(tools.get("datacircle_search_plans").getParameters()[2].getEnums()));
    assertEquals(Collections.singletonList("datacircle_provider"),
        new ArrayList<>(byName(datacircle.tools("provider")).keySet()));
    assertEquals(4, DatacircleTools.all().size());
  }

  @Test
  void listApisMatchesWordsMostFirst() {
    Map<String, Object> out = run("datacircle_list_apis", "query", "email-verification");
    assertEquals(2, out.get("total"));
    List<?> apis = (List<?>) out.get("apis");
    assertEquals("email-verification", ((Map<?, ?>) apis.get(0)).get("slug"));
    assertEquals("email-finder", ((Map<?, ?>) apis.get(1)).get("slug"));
    assertFalse(((Map<?, ?>) apis.get(1)).containsKey("extra"));

    out = run("datacircle_list_apis", "limit", 2.0);
    assertEquals(3, out.get("total"));
    assertEquals(2, ((List<?>) out.get("apis")).size());

    // A tool's own invoke, with no arguments at all.
    out = (Map<String, Object>) tools.get("datacircle_list_apis").invoke(new HashMap<String, Object>());
    assertEquals(3, ((List<?>) out.get("apis")).size());
  }

  @Test
  void bestPlansKeepsThePlansKeysAndGivesTheApisWords() {
    Map<String, Object> out = run("datacircle_best_plans", "slug", "Email Finder", "limit", 99);
    assertEquals("/apis/email-finder/best?limit=50", calls.get(0));
    Map<?, ?> plan = (Map<?, ?>) ((List<?>) out.get("plans")).get(0);
    assertEquals(new BigDecimal("80.5"), plan.get("score"));
    assertFalse(plan.containsKey("aggregators"));

    assertEquals(map("error", "no API has the slug nope"), run("datacircle_best_plans", "slug", "nope"));
    assertTrue(run("datacircle_best_plans", "slug", " ").get("error").toString().contains("slug"));
    assertTrue(run("datacircle_best_plans").get("error").toString().contains("slug"));
  }

  @Test
  void searchPlansTakesAProviderSentAsTheApi() {
    Map<String, Object> out = run("datacircle_search_plans", "api", "Bright Data", "sort", "price", "limit", "5");
    assertEquals("/plans?api=Bright%20Data&sort=price&limit=5", calls.get(0));
    assertEquals("/plans?query=Bright%20Data&sort=price&limit=5", calls.get(1));
    assertTrue(out.get("note").toString().contains("Bright Data"));
    Map<?, ?> plan = (Map<?, ?>) ((List<?>) out.get("plans")).get(0);
    assertEquals(map("provider", "Bright Data", "plan", "Go"), plan);

    run("datacircle_search_plans", "query", "bright data", "sort", "cheapest", "offset", 10);
    assertEquals("/plans?query=bright%20data&offset=10", calls.get(2));
  }

  @Test
  void providerGivesItsBestRankFirst() {
    Map<String, Object> out = run("datacircle_provider", "slug", "Bright Data");
    List<String> slugs = new ArrayList<>();
    for (Object a : (List<?>) out.get("apis")) {
      slugs.add((String) ((Map<?, ?>) a).get("slug"));
    }
    assertEquals(Arrays.asList("z", "y", "x"), slugs);
    Map<?, ?> y = (Map<?, ?>) ((List<?>) out.get("apis")).get(1);
    assertEquals(2, y.get("plans"));
    assertEquals(map("plan", "b", "score", 60), y.get("best"));
    assertEquals(3, out.get("total"));
    assertEquals(2, out.get("ranked"));

    assertEquals(map("error", "no provider has the slug nobody"), run("datacircle_provider", "slug", "Nobody"));
  }

  @Test
  void theResultGoesToTheModelAsJson() {
    String content = JSON.toJSONString(run("datacircle_best_plans", "slug", "email-finder"));
    assertTrue(content.startsWith("{\"api\":\"Employee email\""), content);
    assertTrue(content.contains("\"score\":80.5"), content);
  }

  @Test
  void waitsOnceWhenAskedTo() {
    tooMany.set(1);
    Map<String, Object> out = run("datacircle_list_apis");
    assertEquals(3, out.get("total"));
    assertEquals(2, calls.size());
  }

  @Test
  void anAddressThatDoesNotAnswerIsAnError() {
    Map<String, Tool> nowhere = byName(new DatacircleTools("http://127.0.0.1:1/v1").tools());
    Object out = nowhere.get("datacircle_provider").invoke(map("slug", "x"));
    assertTrue(((Map<?, ?>) out).get("error").toString().startsWith("Datacircle's API could not be reached"));
  }

  @Test
  void slugsAreTheApisOwn() {
    assertEquals("bright-data", Client.slugify(" Bright Data "));
    assertEquals("cafe-io", Client.slugify("Café.io"));
    assertEquals("", Client.slugify(null));
  }
}
