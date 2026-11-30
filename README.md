# Datacircle tools for Agents-Flex

Find the best GTM APIs. We benchmark all the GTM APIs and we put the results on our website: https://datacircle.dev

This Java library gives [Agents-Flex](https://github.com/agents-flex/agents-flex) four tools on Datacircle's open API, https://api.datacircle.dev/v1. You need no key and no account.

| Tool | What the tool gives | Call |
| --- | --- | --- |
| `datacircle_list_apis` | Every GTM API on Datacircle, with the API's slug, number of plans, number of providers and best plan | `GET /apis` |
| `datacircle_best_plans` | One API's plans, sorted by score out of 100, best first. Each plan comes with a rank and a price per 1,000 calls | `GET /apis/{slug}/best` |
| `datacircle_search_plans` | Plans that match a provider or plan name, on all APIs or on one API. Sort by score, provider or price | `GET /plans` |
| `datacircle_provider` | The APIs a provider sells, and the provider's rank on each API | `GET /providers/{slug}` |

## Install

The library is on [JitPack](https://jitpack.io/#waynehamadi/agents-flex-datacircle). With Maven:

```xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>

<dependency>
  <groupId>com.github.waynehamadi</groupId>
  <artifactId>agents-flex-datacircle</artifactId>
  <version>0.1.0</version>
</dependency>
```

With Gradle:

```groovy
repositories {
    maven { url 'https://jitpack.io' }
}

dependencies {
    implementation 'com.github.waynehamadi:agents-flex-datacircle:0.1.0'
}
```

The library needs Java 8 or later and agents-flex-core 2.0.0 or later. The library uses the agents-flex-core in your app. Your app keeps the same Agents-Flex version.

## Use the tools

Add the tools to a prompt, then run the tool calls until the chat model answers:

```java
import com.agentsflex.core.model.chat.response.AiMessageResponse;
import com.agentsflex.core.prompt.MemoryPrompt;
import dev.datacircle.agentsflex.DatacircleTools;

MemoryPrompt prompt = new MemoryPrompt();
prompt.addTools(DatacircleTools.all());
prompt.addUserMessage("Which email finder API plans are best?");

AiMessageResponse response = chatModel.chat(prompt);
while (response.hasToolCalls()) {
    prompt.addMessage(response.getMessage());
    prompt.addMessages(response.executeToolCallsAndGetToolMessages());
    response = chatModel.chat(prompt);
}
System.out.println(response.getMessage().getContent());
```

An `agents-flex-agent` agent (2.2.7 or later) takes the tools the same way:

```java
import com.agentsflex.agent.Agent;
import com.agentsflex.agent.AgentRunner;
import com.agentsflex.agent.AgentTurn;

Agent agent = Agent.builder("plans")
    .instructions("Answer with the tools you are given.")
    .chatModel(chatModel)
    .tools(DatacircleTools.all())
    .build();

AgentTurn turn = new AgentRunner().run(agent, "Which email finder API plans are best?");
System.out.println(turn.getFinalOutput());
```

To add only some of the tools, name their methods: `new DatacircleTools().tools("bestPlans", "searchPlans")`. The methods are `listApis`, `bestPlans`, `searchPlans` and `provider`.

`prompt.addToolsFromObject(new DatacircleTools())` works too. But on Agents-Flex 2.2.7 and 2.3.2, the tool schema from `addToolsFromObject` leaves out the three values of `sort`. `DatacircleTools.all()` and `tools()` keep the three values.

Each tool gives back a map. Agents-Flex sends the map to the model as JSON. Each plan comes with a rank, provider, plan, score, price per 1,000 (`perThousand`, in dollars) and a page on datacircle.dev. That page lists every field. The API may give no data, as for an unknown slug. Then the tool returns `{"error": "..."}` with the API's own message. The model can then call again. If the tool can't reach the API, the result is also `{"error": "..."}`.

`new DatacircleTools(baseUrl, timeout)` sets the API address and the time limit for each call (30 seconds by default).

## Network

Each tool call makes one HTTPS GET request to https://api.datacircle.dev/v1 and nothing else. The request holds only the tool's own arguments: no key, no config, nothing from your chats. The API takes up to 60 calls a minute from one IP address. The tool waits once, for a minute at most, when the API asks the tool to wait. The library's one dependency is agents-flex-core. The library stores nothing.

## Links

- Datacircle: https://datacircle.dev
- The API: https://datacircle.dev/api
- The API's spec: https://api.datacircle.dev/v1/openapi.json
- What each key means: https://datacircle.dev/fields

MIT license.
