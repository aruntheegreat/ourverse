// Turns a failed `npm run test:rules` log into GitHub Actions annotations, so
// the failure can be read from the API without downloading the job log.
//
//   node scripts/ci-report-rules.mjs rules-test.log
import { readFileSync } from 'node:fs';

const log = readFileSync(process.argv[2] ?? 'rules-test.log', 'utf8');
const lines = log.split('\n');
const indentOf = (line) => line.length - line.trimStart().length;

// node --test writes TAP: "not ok <n> - <name>", then a YAML block whose
// "error: |-" entry holds the assertion message.
const failures = [];
for (let i = 0; i < lines.length; i += 1) {
  const match = /^\s*not ok \d+ - (.*?)(?:\s+#.*)?$/.exec(lines[i]);
  // The line for the test file itself is "not ok" whenever any case failed.
  if (!match || /\.mjs$/.test(match[1])) continue;
  const indent = indentOf(lines[i]);
  let message = '';
  for (let j = i + 1; j < Math.min(lines.length, i + 40); j += 1) {
    const line = lines[j];
    if (line.trim() !== '' && indentOf(line) <= indent && /^\s*(ok|not ok) \d/.test(line)) break;
    const block = /^(\s*)error: \|-\s*$/.exec(line);
    if (block) {
      const body = [];
      for (let k = j + 1; k < lines.length; k += 1) {
        if (lines[k].trim() !== '' && indentOf(lines[k]) <= block[1].length) break;
        body.push(lines[k].trim());
      }
      message = body.find((entry) => entry !== '') ?? '';
      break;
    }
    const inline = /^\s*error: (.*)$/.exec(line);
    if (inline) {
      message = inline[1];
      break;
    }
  }
  failures.push({ name: match[1], message });
}

const escape = (text) =>
  text.replace(/%/g, '%25').replace(/\r/g, '%0D').replace(/\n/g, '%0A');
const annotate = (title, message) =>
  console.log(`::error title=${escape(title)}::${escape(message)}`);

if (failures.length === 0) {
  // No test failed, so the emulator or the runner itself did not get that far.
  const tail = lines.filter((line) => line.trim() !== '').slice(-25).join('\n');
  annotate('Rules tests did not run', tail.slice(0, 3000));
} else {
  for (const failure of failures.slice(0, 9)) {
    annotate(`Rules test failed: ${failure.name}`, failure.message || '(no message)');
  }
  annotate(`${failures.length} rules test(s) failed`, failures.map((f) => f.name).join('\n'));
}
