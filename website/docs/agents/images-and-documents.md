---
title: Images and documents
description: Send images, documents and audio with a message, attach files to a session, and how a model is told about them.
---

# Images and documents

Demo: `ImageDemo` in `agents/demo/mc-agent-session-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

## In a turn

A message can carry more than text: the input of a `SessionTurnRequest` (by id, a `TurnRequest`)
is a `List<ContentPart>`, made with `SessionTurnRequest.of(parts)`, and `SessionTurnRequest.text(…)`
is its text-only short form; `withFiles(path…)` adds files beside the text. From `ImageDemo`, whose
picture is a green triangle with "73" on it:

```java
ContentPart.Image triangle;
try (InputStream png = ImageDemo.class.getResourceAsStream("/triangle.png")) {
    triangle = ContentPart.Image.of(png.readAllBytes(), "image/png");
}
```

```java
Turn turn = session.run(SessionTurnRequest.of(List.of(ContentPart.text(QUESTION), triangle)));
Usage usage = turn.outcome().map(TurnOutcome::usage).orElse(Usage.ZERO);
System.out.printf("%s%n[%s, %d tokens in, %d out]%n", turn.text(), turn.status(), usage.inputTokens(),
    usage.outputTokens());
```

The parts are `ContentPart.Text`, `Image`, `Audio` and `Document` (`mc-agent-loop-api`), with
`ContentPart.text(…)` as the short form of a text part. The media parts have `of` factories that
carry the bytes inline: `Image.of(bytes, mediaType)` and `Image.of(path)` (png, jpg, gif, webp),
`Document.of(bytes, mediaType, name)` and `Document.of(path)` (pdf, txt, md, csv, html, json),
`Audio.of(bytes, mediaType)` and `Audio.of(path)` (mp3, wav, m4a, ogg, webm, flac). A part that
lives elsewhere is built with its record constructor and a `MediaSource` — `Url(url)` or
`FileId(id)` of the [file store](./persistence/index.md#areas-with-a-switch-of-their-own):
`new ContentPart.Document(new ContentPart.MediaSource.FileId(id), "offer.pdf")`. Whether a model
reads a part depends on the model; the session keeps every part with the message.

## The file store

**`FileStore`** is deliberately small: `save(name, contentType, stream)`
returns a `StoredFile` with a generated id; `find`, `content`, `list`,
`delete` work by id. Which chat or vector store uses a file is somebody else's
association. Content access is stream-based, so consumers stay
backend-agnostic — the built-in `file` backend (`file-store.persistence=file`; formerly `filesystem`) streams from disk
(`<data.base-dir>/<namespace>/files`); an s3-style backend is a `FileStoreBackend`
ServiceLoader drop away.

The Admin UI's chat **file attachments** and the vector-store file upload run
through it.

### How the agent learns about an attachment

A file attached to a chat is copied into the session's own directory, and
the file and document tools are switched on for the session: the agent opens
it by its path. A document is also ingested into the session's vector store
and `vector_search` activated only where the session's agent says so — the
agent form's **Add uploaded files to the search index**, kept in the agent's
metadata as `uploadIndexing: SEARCH_INDEX` — or where the attach chooses it:
the `SessionAttachmentService` call with `Indexing.SEARCH_INDEX` or `NONE`
instead of `AS_AGENT`, the REST endpoint `POST /api/sessions/{id}/attachments`
with `indexing` (`search_index`, `none` or `as_agent`: over REST in lower case). Indexing is the way into a large file and needs an
embedding model; without it no embedding model is asked. An
ingestion that fails leaves the file attached and unindexed, and the answer
says why — for a scanned PDF, that no text was found in it. Files indexed
before stay searchable. An **image** is never indexed, and an image or
**PDF** is also sent with the next message (see
[images and documents](#images-and-documents-as-message-parts) below). For
every other file the model is told twice, in two different places:

- **In the user's next message.** That message records the newly attached
  files in its metadata; when the request is built, the model reads a short
  system note ahead of the user's text — the file names, their kind, and
  how to reach them: a file stored on disk by its path, with the file and
  document tools; a file without a path through `vector_search`, where it
  is indexed, because it is not on the filesystem. The stored text stays what the user typed; the
  chat shows a 📎 line above it.
- **In the system prompt.** An "Attached files" section lists every file
  currently attached, rendered fresh each round.

Removing a file is announced the same way: the next user message records
it as removed and the model reads a note that the content is no longer
available and must not be searched for. Neither event rewrites an earlier
message — the record is read in order, so a file attached again after a
removal is announced again, and an attach notice names only files that are
still attached. All of this is rendered by the `AttachmentPlugin` when the
request to the model is built.

### Images and documents as message parts

A message is made of **content parts** — its text, plus the images and
files sent with it, referenced by the id the file store holds them under.
An image or PDF attached to the chat becomes a part of the user's next
message, so a model that reads it sees the picture with the question. In the
Admin UI's chat an image is attached through **+ → Add images**, or pasted
from the clipboard into the message input (a screenshot, a copied picture);
text that lies on the clipboard beside the image is pasted into the input as
well. Until the message is sent its images stand as thumbnails in the input,
each with a **×** that removes it again:

- The model's `LlmConfig` says what it reads — `capabilities` with `VISION`
  for images, `DOCUMENTS` for PDFs, or the provider's default when the config
  declares nothing (see the
  [LLM config reference](./llm-configs-reference.md)). A part the model
  reads travels inline, as the provider's content block; otherwise a
  placeholder line stands in for it — what the file is, and why it is not
  here. A PDF a model does not read still reaches it through the
  document tools, or `vector_search` where it is indexed. One caveat on OpenAI-compatible
  servers: the `file` content block is OpenAI's own (OpenRouter and Azure
  take it too); on LM Studio, Ollama, Groq, Mistral and the like a config
  that declares `DOCUMENTS` gets the document as a text note, images as
  usual.
- The working-memory budget counts media at an estimate — 1,600 tokens per
  image, one token per 100 bytes of a document, at least 1,000 — since
  there is no text to count. The LLM call trace records the request with
  the base64 payloads replaced by a note (media type and length), so the
  trace store does not grow by the size of every attachment.
- Media goes with the message **in the current turn only**. A request
  repeats the whole history, and an image repeated in every request costs
  its tokens every time. From the next turn on the placeholder names the
  file and the agent asks for it again with the `view_attachment` tool,
  which inserts the image or document as a message of its own into the
  running turn. The tool is activated for a session when an image or PDF is
  attached; the chat shows the re-shown attachment as such.
- The chat bubble shows the image; the REST API accepts parts in the JSON
  chat body, the protocol bridge accepts `Image` and `Document` parts, and
  a `TurnRequest` with those parts, handed to `TurnService.run(…)`, takes them in an embedding.

Images are not named in the attachment notice or the system-prompt
section — they are not indexed, and the part (or its placeholder) speaks
for itself.

How an indexed document is searched: [Knowledge (vector stores)](./knowledge.md).
