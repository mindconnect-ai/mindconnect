# mc-agent-loop-tools-demo

**Library user with our tools:** A Java developer who wants an agent loop inside their own program,
with the tools mindconnect ships: files, bash and the web.

The agent loop as a plain library, like [`mc-agent-loop-demo`](../mc-agent-loop-demo/README.md),
but its tools are the real plugins, found on the classpath through the tool SPI. No harness, no
server, no storage.

## What it shows

[`ToolsAgentDemo`](src/main/java/ai/mindconnect/demo/loop/tools/ToolsAgentDemo.java) asks for a web
search, a note written to a file and the file shown with bash. Files and bash work in a fresh
temporary directory, which stays for a look:

```
workspace: /var/folders/.../T/mc-agent-loop-tools-demo9338344981918993854
tools: [file_list, file_read, file_write, grep, glob, bash, web_search, web_read]
> Search the web for the current Java LTS release and its release date. Write a short note ...
  calls web_search {query=current Java LTS release release date ..., max_results=5, include_content=true}
  web_search -> Provider answer (generated — treat as a lead, cite the sources below): The current Java LTS ...
  calls file_write {path=notes.md, content=Current Java LTS release: Java 25. ...}
  file_write -> Written 224 chars to /var/folders/.../notes.md
  calls bash {command=cat -n notes.md && echo '---' && wc -l notes.md}
  bash -> 1 Current Java LTS release: Java 25. ...
Done — I wrote the note to `notes.md` and showed it with its line count.
[COMPLETED after 4 round(s), 12999 tokens in, 190 out]
```

Run it (paid calls to OpenAI and Tavily; the keys come from `OPENAI_API_KEY` and `TAVILY_API_KEY`
in the environment or the repository's `mc.env`; without a Tavily key there is no `web_search`):

```bash
mvn -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.ToolsAgentDemo
```

## How the plugins reach the loop

1. `SpiToolRegistry` loads every `ToolFactory` on the classpath and binds it to a
   `MapToolEnvironment`: `web_search` needs a `JsonMapperFactory` and the Tavily key there.
2. Each offered tool is resolved for a `ToolCallScope` whose working directory is the workspace;
   files and bash stay below it.
3. `PluginToolResolver` from `mc-agent-loop-tools` offers the loop the resolved tools; the loop's
   `SynchronousToolExecutor` runs them, as it runs the plain functions of the first demo.

## What it pulls in

Seven dependencies in `pom.xml` and a logger; 115 jars at run time. 87 of them come with
`mc-agent-tools-web` through `mc-agent-tools-document`: Tika with its standard parsers, PDFBox and
POI, which `web_read` uses to turn pages and documents into text.

```
mc-agent-loop-tools-demo
+- mc-agent-loop, mc-agent-loop-llm, mc-llm-gateway, mc-llm-providers   (as in mc-agent-loop-demo)
+- mc-agent-loop-tools         -> mc-agent-loop-api, mc-agent-tool-spi (PluginToolResolver)
+- mc-agent-tools              -> mc-agent-tool-spi -> mc-agent-domain, mc-schema
+- mc-agent-tools-web          -> mc-agent-tools-document -> jsoup, tika-core,
|                                 tika-parsers-standard-package, pdfbox, poi-ooxml, ...
\- slf4j-simple (runtime)
```

## What is in the way

- **Finding the plugins is the user's.** `ToolPlugins` builds the environment, loads the plugins and
  makes the scope for the workspace, the same in every program.
- **The tool SPI asks for the harness's words.** Resolving a tool takes an `AgentTool` and a
  `ToolCallScope` with a `UserId` and a `SessionId`, though the demo only means "this tool, in this
  directory".
- **The environment is found by trial.** That `web_search` wants a `JsonMapperFactory` service and
  the string `tavilyApiKey` shows only in its factory's code.
- **The web tools bring a document converter.** 87 jars for `web_read`; a program that only
  searches takes them too.
- **Log4j complains.** Something in the document converter's tree logs through the Log4j API and
  finds no provider; the demo runs anyway.
