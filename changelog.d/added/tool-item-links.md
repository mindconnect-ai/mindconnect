- **tools:** **mail and calendar tools can hand out links that open an item.**
  A host with a mail or calendar screen provides a `MailLink` or `EventLink`
  in the tool environment (a Spring bean is enough); every message or
  appointment `mail_list`, `mail_read`, `calendar_events` and `calendar_read`
  name then carries a `link:` line, and the list tools tell the model to link
  an item it mentions with exactly that link. Without one nothing changes.
