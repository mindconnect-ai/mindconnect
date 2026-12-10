package ai.mindconnect.agent.session.service;

import java.util.function.Function;

import ai.mindconnect.plugin.hook.HookPoint;

/**
 * Runs work at a hook point. The turn service's classes get this and not the
 * plugin registry: they may let others take part in what they do, they may
 * not look services up.
 */
@FunctionalInterface
public interface HookRunner {

    <C, R> R run(HookPoint<C, R> point, C context, Function<C, R> work);
}
