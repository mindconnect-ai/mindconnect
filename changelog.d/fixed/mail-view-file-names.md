- **mail:** **two users can no longer share one mail-views file.** The file
  name of a user id was cut down to letters, digits and `._@-`, so ids such as
  `a b` and `a_b` wrote into the same file. The name is now URL-encoded; a
  file under its old name is moved to the new one the first time it is read,
  and the Postgres store's import from the files picks it up the same way.
