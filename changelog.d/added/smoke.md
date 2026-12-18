- **agents:** **a model that costs nothing, for testing a running server.** The new
  `mc-agent-starter-scripted-model` offers the LLM provider `scripted`, whose answers the user
  message scripts (tool calls, sub-agents, streamed or held answers, provider errors); it is in no
  distribution and off unless `mindconnect.llm.scripted.enabled=true`. A provider of an
  application's own — an `LlmModelProvider` and an `LlmModelBundle` bean — may now be named by a
  config under `mindconnect.llm.configs`.
