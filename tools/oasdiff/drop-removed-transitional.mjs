// Prepares the base spec for the breaking-change check (docs/api-style-guide.md §0 and §6.1; lead architect,
// 2026-12-12): a transitional operation that the BASE marks both x-vcell-transitional: true and deprecated: true, and
// that the revision no longer has, is dropped from the base, so oasdiff does not report its removal. §0 retires a
// transitional operation in two steps, deprecated (with x-sunset) first and removed later, so a transitional operation
// removed without having been deprecated in the base is left in and its removal is reported. Nothing else changes, so
// every other breaking change, to a transitional operation or any other, is still reported, and so is the removal of
// any unmarked operation.
//
//   node drop-removed-transitional.mjs <base.json> <revision.json> <out.json>
//
// Inputs are JSON (check-breaking.sh converts the YAML). Prints each dropped operation.
import { readFileSync, writeFileSync } from "node:fs";

const [basePath, revisionPath, outPath] = process.argv.slice(2);
if (!basePath || !revisionPath || !outPath) {
  console.error("usage: node drop-removed-transitional.mjs <base.json> <revision.json> <out.json>");
  process.exit(2);
}
const METHODS = ["get", "put", "post", "patch", "delete", "head", "options", "trace"];
const base = JSON.parse(readFileSync(basePath, "utf8"));
const revision = JSON.parse(readFileSync(revisionPath, "utf8"));

for (const [path, item] of Object.entries(base.paths || {})) {
  for (const method of METHODS) {
    const op = item[method];
    if (!op || op["x-vcell-transitional"] !== true) continue;
    if (revision.paths?.[path]?.[method]) continue;          // still there: checked as usual
    if (op.deprecated !== true) {                            // §0: deprecated first, removed later
      console.log(`Removal NOT allowed (transitional but not deprecated in the base, style guide §0): ` +
                  `${method.toUpperCase()} ${path} ${op.operationId ?? ""}`);
      continue;
    }
    delete item[method];
    console.log(`Removal allowed (transitional and deprecated, style guide §0): ${method.toUpperCase()} ${path} ${op.operationId ?? ""}`);
  }
  if (!METHODS.some((m) => item[m])) delete base.paths[path];  // no operation left: the path goes with them
}
writeFileSync(outPath, JSON.stringify(base));
