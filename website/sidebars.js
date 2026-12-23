// @ts-check

/** @type {import('@docusaurus/plugin-content-docs').SidebarsConfig} */
const sidebars = {
  mainSidebar: [
    'intro',
    'about-this-version',
    {
      type: 'category',
      label: 'Agents',
      items: [
        {
          type: 'category',
          label: 'Get started',
          items: [
            'agents/quickstart',
            'agents/dependencies',
            'agents/tour',
            'agents/choose-your-level',
            'agents/run-admin-ui',
          ],
        },
        {
          type: 'category',
          label: 'Build agents',
          items: [
            'agents/tools',
            'agents/tools-per-user',
            'agents/streaming',
            'agents/steering',
            'agents/images-and-documents',
            'agents/mcp',
            'agents/knowledge',
            'agents/approvals',
            'agents/sub-agents',
            'agents/skills',
            'agents/sessions',
            'agents/guards-and-hooks',
            'agents/project-workflows',
            'agents/testing',
          ],
        },
        {
          type: 'category',
          label: 'Multi-user & applications',
          items: [
            'agents/many-users',
            'agents/scope',
            'agents/permissions',
            'agents/coding-harness',
            'agents/virtual-env',
            'agents/spring-starter',
            'agents/quarkus',
            'agents/agent-loop',
            'agents/extensions',
          ],
        },
        {
          type: 'category',
          label: 'Run & operate',
          items: [
            {
              type: 'category',
              label: 'Persistence',
              link: {type: 'doc', id: 'agents/persistence/index'},
              items: [
                'agents/persistence/files',
                'agents/persistence/postgres',
                'agents/persistence/retention',
                'agents/persistence/migrations',
                'agents/persistence/custom-store',
                'agents/persistence/how-it-works',
              ],
            },
            'agents/memory',
            'agents/authentication',
            'agents/llm-gateway',
            'agents/registry',
          ],
        },
        {
          type: 'category',
          label: 'Apps',
          items: [
            {
              type: 'category',
              label: 'Admin UI',
              link: {type: 'doc', id: 'agents/admin-ui/index'},
              items: [
                'agents/admin-ui/deploying',
                'agents/admin-ui/agents',
                'agents/admin-ui/llm-configs',
                'agents/admin-ui/tools',
                'agents/admin-ui/skills',
                'agents/admin-ui/vector-stores',
                'agents/admin-ui/initial-data-updates',
                'agents/admin-ui/extensions',
              ],
            },
            'agents/rest-api',
            'agents/voice',
            'agents/cli',
          ],
        },
        {
          type: 'category',
          label: 'Concepts',
          items: [
            'agents/architecture',
            'agents/plugins',
            'agents/prompt-renderer',
            'agents/how-it-compares',
          ],
        },
        {
          type: 'category',
          label: 'Reference',
          items: [
            'agents/capabilities',
            'agents/modules',
            'agents/built-in-tools',
            'agents/hook-points',
            'agents/bundled-agents',
            'agents/agent-json',
            'agents/llm-config-json',
            'agents/llm-configs-reference',
            'agents/initial-data',
            'agents/environment-variables',
            'agents/migration-from-0.8.4',
          ],
        },
      ],
    },
    {
      type: 'link',
      label: 'Semantic UI ↗',
      href: 'https://mindconnect-ai.github.io/mc-semantic-ui/',
    },
    {
      type: 'category',
      label: 'Workflow',
      link: {type: 'doc', id: 'workflow/overview'},
      items: [
        'workflow/how-it-works',
        'workflow/getting-started',
        'workflow/step-reference',
        'workflow/puml-reference',
        'workflow/miniscript',
        'workflow/variable-scope',
        'workflow/custom-steps',
      ],
    },
    {
      type: 'category',
      label: 'Task queue',
      link: {type: 'doc', id: 'taskqueue/overview'},
      items: [
        'taskqueue/getting-started',
        'taskqueue/suspend-and-wake',
        'taskqueue/channels',
        'taskqueue/persistence-and-clustering',
        'taskqueue/scheduling',
      ],
    },
  ],
};

export default sidebars;
