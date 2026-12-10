- **agents:** **`bash` no longer hands the server's environment to the model.**
  A command started with every variable of the server, the database password,
  the provider keys and the encryption key among them; it now inherits only
  what a command needs (`PATH`, `HOME`, locale, proxies), as MCP servers do.
  **Action needed:** a command that relied on another variable (`GH_TOKEN`)
  needs it listed in `mindconnect.tools.bash.inherited-variables`.
- **agents:** **`web_read` and `web_read_browser` no longer read internal
  addresses.** A URL the model took from a page could reach loopback, the
  private network or a cloud's metadata service, and `web_read_browser` read
  `file:` paths of the server. Both now read public `http` and `https` pages
  only, every redirect checked. **Action needed:** an installation whose agents
  read internal pages sets `mindconnect.tools.web.internal-addresses=true`.
