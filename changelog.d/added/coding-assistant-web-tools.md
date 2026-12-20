- **agents:** **the bundled `coding-assistant` looks things up on the web**: it has `web_search` and
  `web_read`, for a library's documentation, an error message or what changed in a version.
  `web_search` needs `TAVILY_API_KEY`; without it the agent reads pages it knows the address of. A
  namespace seeded before keeps its stored agent: add the two tools to it in the Admin UI.
