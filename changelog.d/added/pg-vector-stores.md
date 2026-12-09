- **agents:** **Under Postgres persistence the vector stores keep nothing in
  files.** Their templates, instances and members are rows
  (`mc_vector_store_template`, `mc_vector_store_instance`,
  `mc_vector_store_member`), filled once per namespace from
  `vector-stores/templates` and `vector-stores/instances`, and their chunks are
  in the table `mc_embedding` of the application's own database, without a
  `mindconnect.vector-store.url`. A database without pgvector — the plain
  `postgres:16-alpine` image — keeps the index in files, with one warning at
  start naming the fix: pgvector built into the image (an Alpine build for an
  Alpine data directory).
