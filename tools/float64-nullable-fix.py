#!/usr/bin/env python3
"""Lets the generated Python client accept null where the spec allows a missing Float64 (Float64OrNull).

docs/api-style-guide.md §2.5 rule 3: the Python client maps the spec's Float64 and Float64OrNull schemas onto float,
which refuses None. This reads tools/openapi.yaml, finds every property that is a Float64OrNull (or a list of them)
and rewrites exactly its declaration in the generated model, `float` -> `Optional[float]`. It fails if a declaration
it expects is not there, so a generator change cannot make it a silent no-op. (TypeScript needs no fix: its
Float64OrNull is a hand-written type that includes null.)

Usage: float64-nullable-fix.py <openapi.yaml> <python models dir>
"""
import re
import sys

import yaml

FLOAT64_OR_NULL = "#/components/schemas/Float64OrNull"


def is_float64_or_null(schema):
    return isinstance(schema, dict) and schema.get("$ref") == FLOAT64_OR_NULL


def snake(name):
    return re.sub(r"(?<!^)(?=[A-Z])", "_", name).lower()


def patch(path, pattern, replacement, what):
    with open(path) as f:
        source = f.read()
    patched, count = re.subn(pattern, replacement, source, flags=re.MULTILINE)
    if count != 1:
        sys.exit(f"float64-nullable-fix: {what}: expected one declaration matching {pattern!r} in {path}, found {count}")
    with open(path, "w") as f:
        f.write(patched)


def main(spec_path, python_models):
    with open(spec_path) as f:
        spec = yaml.safe_load(f)
    fixed = 0
    for name, schema in spec.get("components", {}).get("schemas", {}).items():
        for prop, value in (schema.get("properties") or {}).items():
            is_list = value.get("type") == "array" and is_float64_or_null(value.get("items"))
            if not is_list and not is_float64_or_null(value):
                continue
            py_type, py_nullable = ("List[float]", "List[Optional[float]]") if is_list else ("float", "Optional[float]")
            patch(f"{python_models}/{snake(name)}.py",
                  rf"^(    {snake(prop)}: (?:Optional\[)?){re.escape(py_type)}",
                  rf"\g<1>{py_nullable}", f"{name}.{prop}")
            fixed += 1
    print(f"float64-nullable-fix: {fixed} Float64OrNull properties")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
