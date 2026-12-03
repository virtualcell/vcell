// Compares a Spectral JSON report with the recorded baseline (docs/api-style-guide.md §4.2).
//
//   node baseline-compare.mjs <spectral-report.json> <baseline.txt> [--update]
//
// A finding's fingerprint is its rule code plus its JSON path in the spec, e.g.
//   vcell-path-casing<TAB>["paths","/api/v1/Simulation/{simID}/startSimulation"]
// Line numbers are deliberately NOT part of it: the spec is regenerated, and an unrelated
// addition must not make every finding below it look new. The baseline is a multiset, so a rule
// that fires twice on one path is recorded twice.
//
// Fails (exit 1) on a finding of severity error or warn that the baseline does not hold.
// info and hint findings are review prompts, never failures. Baseline entries that no longer
// occur are reported but do not fail; run with --update to shrink the baseline.
import { readFileSync, writeFileSync } from "node:fs";

const [reportPath, baselinePath, flag] = process.argv.slice(2);
if (!reportPath || !baselinePath) {
  console.error("usage: node baseline-compare.mjs <spectral-report.json> <baseline.txt> [--update]");
  process.exit(2);
}

const SEVERITY = ["error", "warn", "info", "hint"];
const report = JSON.parse(readFileSync(reportPath, "utf8"));
if (!Array.isArray(report)) {
  console.error(`${reportPath} is not a Spectral JSON report`);
  process.exit(2);
}
const gated = report.filter((f) => f.severity <= 1);
const fingerprint = (f) => `${f.code}\t${JSON.stringify(f.path)}`;

if (flag === "--update") {
  const header = [
    "# Spectral baseline for legacy /api/v1 (docs/api-style-guide.md §4.2). One finding per line:",
    "# rule code, TAB, JSON path in tools/openapi.yaml. Written by tools/spectral/lint.sh --update-baseline.",
    "# Never add /api/v2 findings here: new code has no baseline.",
  ];
  const lines = gated.map(fingerprint).sort();
  writeFileSync(baselinePath, [...header, ...lines].join("\n") + "\n");
  console.log(`Wrote ${lines.length} baseline entries to ${baselinePath}`);
  process.exit(0);
}

const remaining = new Map();
for (const line of readFileSync(baselinePath, "utf8").split("\n")) {
  if (line.trim() === "" || line.startsWith("#")) continue;
  remaining.set(line, (remaining.get(line) || 0) + 1);
}

const fresh = [];
for (const f of gated) {
  const key = fingerprint(f);
  const n = remaining.get(key) || 0;
  if (n > 0) remaining.set(key, n - 1);
  else fresh.push(f);
}

const gone = [...remaining].filter(([, n]) => n > 0);
console.log(`Spectral: ${report.length} findings, ${gated.length} at error/warn, ` +
            `${gated.length - fresh.length} in the baseline, ${fresh.length} new.`);
if (gone.length > 0) {
  const count = gone.reduce((s, [, n]) => s + n, 0);
  console.log(`::notice::${count} baseline entries no longer occur; shrink the baseline with ` +
              `tools/spectral/lint.sh --update-baseline`);
}
for (const f of fresh) {
  const line = f.range ? f.range.start.line + 1 : 0;
  const where = f.path.join(" > ");
  console.log(`::error file=tools/openapi.yaml,line=${line}::${f.code} (${SEVERITY[f.severity]}): ${f.message} [${where}]`);
}
if (fresh.length > 0) {
  console.log("New findings are not allowed (style guide §4.2). Fix them; the baseline is only for legacy /api/v1.");
  process.exit(1);
}
