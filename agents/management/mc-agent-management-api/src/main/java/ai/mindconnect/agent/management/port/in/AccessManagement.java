package ai.mindconnect.agent.management.port.in;

import java.util.List;
import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;

/**
 * The groups of the scope's namespace, and who may use which of its definitions — agents, tools, MCP
 * servers, vector stores, skills, LLM configs, workflows — and its members in their roles. A definition without grants is open to every member of the namespace;
 * one with grants is for the groups ({@code group:<name>}) and people ({@code user:<email>}) they name and
 * the namespace's managers, and missing from everybody else's lists. Every call needs
 * {@link AccessAction#MANAGE} on the namespace and throws {@code AccessDeniedException} without it; every
 * change is told to the access policy's listeners.
 */
public interface AccessManagement {

    /** The namespace's members by e-mail, each in their role: its admins, then its users. */
    Map<Email, NamespaceRole> getMembers();

    /**
     * Makes {@code member} a member in {@code role}: invites an address not listed yet — somebody who has never
     * signed in included, whose first sign-in finds it — or changes the role of one that is. A bare name is
     * qualified with the installation's domain. The namespace service's own rules hold too: the scope's user
     * must shape the namespace, the creator stays an admin, the open default namespace lists nobody.
     *
     * @throws IllegalArgumentException where those rules refuse, or for no user in the scope
     */
    void setMember(Email member, NamespaceRole role);

    /** Takes {@code member} out of the namespace; the creator cannot be, and an address not listed is no change. */
    void deleteMember(Email member);

    /** The namespace's groups by name, each with its members by e-mail. */
    Map<String, Set<Email>> getGroups();

    /**
     * Makes {@code group} of exactly {@code members}, or replaces the members it had. A bare name is qualified
     * with the installation's domain, as an invitation is.
     *
     * @throws IllegalArgumentException for a member that is no e-mail address
     */
    void setGroupMembers(String group, Set<Email> members);

    /** Deletes {@code group}; the grants that named it name it no longer. */
    void deleteGroup(String group);

    /** The grants that cover {@code what}: on its name, or on a pattern of names that matches it. */
    List<AccessGrant> getGrants(AccessResource what);

    /**
     * Restricts {@code what} to {@code grantees} and the managers: {@code group:<name>} and {@code user:<email>}
     * entries — a bare name qualified as an invitation's is — replacing the {@code USE} grant on the same name.
     * A name with {@code *} stands for every definition of the kind it matches, as
     * {@code AccessResource.Tool.of("bank_*")}. Grants with another action, stored earlier, stay in force.
     *
     * @param action {@code USE}, which reading comes with, or null for it; managing is the managers' alone
     * @throws IllegalArgumentException for a session or a namespace, which are no definitions, an entry that
     *                                  names nobody, another action than {@code USE}, or the open default
     *                                  namespace, where everyone manages and a grant would restrict nobody
     */
    void setGrants(AccessResource what, Set<String> grantees, AccessAction action);

    /** Takes the grants on {@code what}'s name away: open to every member of the namespace again. */
    void clearGrants(AccessResource what);
}
