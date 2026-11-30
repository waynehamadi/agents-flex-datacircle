package dev.datacircle.agentsflex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.agentsflex.core.message.ToolCall;
import com.agentsflex.core.model.chat.tool.Tool;
import com.agentsflex.core.model.chat.tool.ToolExecutor;
import com.alibaba.fastjson2.JSON;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** One call of each tool on https://api.datacircle.dev/v1: DATACIRCLE_LIVE=1 ./mvnw test */
@EnabledIfEnvironmentVariable(named = "DATACIRCLE_LIVE", matches = "1")
class DatacircleToolsLiveTest {

  @SuppressWarnings("unchecked")
  private static Map<String, Object> run(String name, String arguments) {
    Tool tool = null;
    for (Tool t : DatacircleTools.all()) {
      if (t.getName().equals(name)) {
        tool = t;
      }
    }
    Map<String, Object> out = (Map<String, Object>) new ToolExecutor(tool, new ToolCall("c", name, arguments))
        .execute();
    String json = JSON.toJSONString(out);
    System.out.println(name + " " + arguments + " -> " + json.substring(0, Math.min(300, json.length())));
    assertFalse(out.containsKey("error"), json);
    return out;
  }

  @Test
  void eachToolAnswers() {
    Map<String, Object> apis = run("datacircle_list_apis", "{\"query\": \"email\", \"limit\": 3}");
    assertTrue(((Number) apis.get("total")).intValue() > 0);

    Map<String, Object> best = run("datacircle_best_plans", "{\"slug\": \"email-finder\", \"limit\": 3}");
    assertEquals(3, ((List<?>) best.get("plans")).size());

    Map<String, Object> found = run("datacircle_search_plans", "{\"query\": \"bright data\", \"sort\": \"price\"}");
    assertTrue(((Number) found.get("total")).intValue() > 0);

    Map<String, Object> provider = run("datacircle_provider", "{\"slug\": \"Bright Data\"}");
    assertTrue(((Number) provider.get("total")).intValue() > 0);

    Map<String, Object> args = new HashMap<>();
    args.put("slug", "nope-nope");
    Object missing = new DatacircleTools().tools("bestPlans").get(0).invoke(args);
    assertTrue(((Map<?, ?>) missing).get("error").toString().startsWith("no API has the slug"));
  }
}
