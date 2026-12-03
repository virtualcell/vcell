#!/usr/bin/env python3
"""Lets the generated Python client accept null where the spec allows a missing Float64 (Float64OrNull).

docs/api-style-guide.md §2.5 rule 3: the Python client maps the spec's Float64 and Float64OrNull schemas onto float,
which refuses None. This finds every property of tools/openapi.yaml that is a Float64OrNull (or a list of them) and
rewrites exactly its declaration in the generated model, `float` -> `Optional[float]`. (TypeScript needs no fix: its
Float64OrNull is a hand-written type that includes null.)

Standard library only: the spec is read line by line in the layout SmallRye writes it (schemas at 4 spaces under
`components: schemas:`, properties at 8, a list's `items:` at 10). It fails rather than guesses: if any Float64OrNull
reference in the file is not one of those properties, or a declaration it expects is missing or of another type.
It is idempotent: a declaration already Optional is left as it is.

Usage: float64-nullable-fix.py <openapi.yaml> <python models dir>
"""
import re
import sys

REF = "$ref: '#/components/schemas/Float64OrNull'"


def snake(name):
    return re.sub(r"(?<!^)(?=[A-Z])", "_", name).lower()


def nullable_properties(spec_path):
    """[(schema, property, is_list)] for every Float64OrNull property; exits if a reference is not one."""
    found = []
    references = 0
    in_schemas = False
    schema = prop = None
    in_items = False
    with open(spec_path) as f:
        for line in f:
            line = line.rstrip("\n")
            if REF in line:
                references += 1
            if line == "components:":
                continue
            if line == "  schemas:":
                in_schemas = True
                continue
            if in_schemas and line and not line.startswith("  "):
                in_schemas = False   # a later top-level key
            if not in_schemas:
                continue
            m = re.fullmatch(r"    (\w+):", line)
            if m:
                schema, prop, in_items = m.group(1), None, False
                continue
            m = re.fullmatch(r"        (\w+):", line)
            if m:
                prop, in_items = m.group(1), False
                continue
            if prop is None:
                continue
            if line == "          items:":
                in_items = True
            elif in_items and line == "            " + REF:
                found.append((schema, prop, True))
            elif line == "          " + REF:
                found.append((schema, prop, False))
    if references != len(found):
        sys.exit(f"float64-nullable-fix: {spec_path} has {references} Float64OrNull references, "
                 f"{len(found)} of them properties this script understands; update it")
    return found


def patch(path, field, is_list, what):
    """Makes the declaration of `field` nullable; True if it changed, False if it already was."""
    plain, nullable = ("List[float]", "List[Optional[float]]") if is_list else ("float", "Optional[float]")
    with open(path) as f:
        source = f.read()
    declarations = re.findall(rf"^    {field}: .*$", source, flags=re.MULTILINE)
    if len(declarations) != 1:
        sys.exit(f"float64-nullable-fix: {what}: expected one declaration of {field} in {path}, found {len(declarations)}")
    declaration = declarations[0]
    if re.match(rf"    {field}: (?:Optional\[)?{re.escape(nullable)}", declaration):
        return False
    if not re.match(rf"    {field}: (?:Optional\[)?{re.escape(plain)}", declaration):
        sys.exit(f"float64-nullable-fix: {what}: {path} declares it as neither {plain} nor {nullable}: {declaration}")
    patched = declaration.replace(plain, nullable, 1)
    with open(path, "w") as f:
        f.write(source.replace(declaration, patched, 1))
    return True


def main(spec_path, python_models):
    changed = 0
    properties = nullable_properties(spec_path)
    for schema, prop, is_list in properties:
        if patch(f"{python_models}/{snake(schema)}.py", snake(prop), is_list, f"{schema}.{prop}"):
            changed += 1
    print(f"float64-nullable-fix: {len(properties)} Float64OrNull properties, {changed} changed")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
