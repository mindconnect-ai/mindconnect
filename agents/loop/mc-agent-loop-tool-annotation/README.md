# mc-agent-loop-tool-annotation

Annotated Java methods as loop tools. Depends on `mc-agent-loop-api` only; JDK reflection.

```java
class Clock {
    @ToolMethod("The current local time in a time zone.")
    String currentTime(@ToolParameter("IANA time zone, such as Europe/Paris") String zone) {
        return ZonedDateTime.now(ZoneId.of(zone)).format(DateTimeFormatter.RFC_1123_DATE_TIME);
    }
}

Clock clock = new Clock();
Tool currentTime = MethodTool.of(clock::currentTime);                      // one method
new AgentLoopBuilder().model(...).toolResolver(MethodToolResolver.of(clock)).build();   // every method
```

- `MethodTool.of(object::method)` makes one method a tool, for a method of up to four parameters;
  `MethodTool.of(Type::staticMethod)` a static one. A lambda, a constructor reference, an unbound
  reference (`Clock::currentTime` for an instance method) or a method without `@ToolMethod` fails in
  `MethodTool.of`. A method reference the compiler has to wrap (to `super`, a varargs method, a
  protected method of another package) counts as a lambda. A reference to an overloaded method does
  not compile; give the tool method a name of its own or use `MethodToolResolver`.
- `MethodToolResolver.of(object)` offers every `@ToolMethod` of the object's class and its superclasses,
  ordered by tool name; both read a method the same way and make the same `ToolDefinition`. Methods and
  classes need not be public.
- `@ToolMethod("...")` is the description; the tool name is the method name in snake case
  (`currentTime` is `current_time`) unless `@ToolMethod(name = ..., description = ...)` gives one.
  `@ToolParameter("...")` is the description; the argument's name is the Java parameter's name, or
  `@ToolParameter(name = ..., description = ...)`. A description given both as value and as
  description fails.
- `@ToolMethod(needsApproval = true)` marks a method that changes something: a call asks before it
  runs unless a permission rule allows it (`needsApproval()` of the `Tool`).
- The schema is what the signature says. Arguments may be `String`, `int`/`long` (boxed too),
  `double`, `boolean`, an enum (a string of its constants), or a `List` of those; `Optional<T>` makes an
  argument optional, every other one is required, a boxed one too. A parameter of type `ToolCall` is
  handed the call and is no argument. Any other type fails when the tool is made.
- A call is checked against the schema before the method runs, as `Tool.of` does; numbers are converted
  from whatever JSON number arrived, and one too large for an `int` fails.
- A returned `ToolOutput` is taken as it is, any other value is the result as its `String.valueOf`; a
  method returning `void` is refused, since a tool returns what the model reads (by `MethodTool.of` it
  does not compile). What the method throws is a failed result with its message.
- The argument name is needed unless the class keeps its parameter names (`-parameters`, which the
  mindconnect build sets). Everything wrong with a method fails when the tool is made, not at the
  model's first call.
- Records and nested objects are not supported as arguments yet.

The module's tests in `src/test/java` are compiled without `-parameters`, those in
`src/test/java-with-parameter-names` with it.
