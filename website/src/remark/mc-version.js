// The version the docs show is the one the build makes: <revision> of the root
// pom.xml. A page writes @mc.version@ wherever it means "this release" — in
// text, in code blocks and in its front matter.
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';

const pom = readFileSync(fileURLToPath(new URL('../../../pom.xml', import.meta.url)), 'utf8');
const found = pom.match(/<revision>([^<]+)<\/revision>/);
if (!found) throw new Error('No <revision> in the root pom.xml');

export const mcVersion = found[1].trim();

export function withVersion(text) {
  return text.replaceAll('@mc.version@', mcVersion);
}

/** Every node that carries text: text, code, inline code, raw HTML. */
export default function remarkMcVersion() {
  const walk = (node) => {
    if (typeof node.value === 'string') node.value = withVersion(node.value);
    if (typeof node.url === 'string') node.url = withVersion(node.url);
    node.children?.forEach(walk);
  };
  return walk;
}
