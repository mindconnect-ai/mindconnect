- **agents:** **an encryption key of the wrong length stops the start.**
  `mindconnect.encryption.secret-key` is used directly as the AES key, so only
  16, 24 or 32 characters work; another length started without a word and
  failed at the first secret stored. It is now refused at start, saying why.
- **agents:** **`NamespaceDemo` runs again.** It created the agents as anna,
  who may not manage agents in `acme`, and stopped with an
  `AccessDeniedException`; the demo and *Many users* now create them as each
  namespace's system.
