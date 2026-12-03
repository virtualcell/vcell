#!/usr/bin/env bash
set -e

#
# Regenerate OpenAPI spec and/or generate API clients (Java, Python, TypeScript-Angular).
#
# Usage:
#   ./tools/openapi-clients.sh                  # generate clients from existing tools/openapi.yaml
#   ./tools/openapi-clients.sh --update-spec    # rebuild vcell-rest, copy spec, then generate clients
#
# The --update-spec flag runs 'mvn clean install -DskipTests' to build vcell-rest,
# which produces the OpenAPI spec via SmallRye OpenAPI, then copies it to tools/openapi.yaml.
# Without the flag, it assumes tools/openapi.yaml is already up to date.
#
# After running, verify downstream compilation:
#   mvn compile test-compile -pl vcell-rest -am
#

generatorCliImage=openapitools/openapi-generator-cli:v7.1.0

scriptDir="$( cd "$( dirname "${BASH_SOURCE[0]}" )" >/dev/null 2>&1 && pwd )"
parentDir="$(dirname "$scriptDir")"

# Parse arguments
UPDATE_SPEC=false
for arg in "$@"; do
    case $arg in
        --update-spec)
            UPDATE_SPEC=true
            ;;
        -h|--help)
            echo "Usage: $0 [--update-spec]"
            echo ""
            echo "  --update-spec    Build vcell-rest and regenerate tools/openapi.yaml before generating clients"
            echo "  (default)        Generate clients from existing tools/openapi.yaml"
            exit 0
            ;;
        *)
            echo "Unknown argument: $arg"
            echo "Usage: $0 [--update-spec]"
            exit 1
            ;;
    esac
done

# Step 1: Optionally rebuild and update the OpenAPI spec
if [ "$UPDATE_SPEC" = true ]; then
    echo "==> Building vcell-rest to generate OpenAPI spec..."
    pushd "$parentDir" > /dev/null
    mvn clean install dependency:copy-dependencies -DskipTests=true
    popd > /dev/null

    echo "==> Copying generated spec to tools/openapi.yaml"
    cp "$parentDir/vcell-rest/target/generated/openapi.yaml" "$scriptDir/openapi.yaml"
fi

# Step 2: Validate the OpenAPI spec
echo "==> Validating openapi.yaml..."
docker run --rm -v "${scriptDir}:/local" ${generatorCliImage} validate -i /local/openapi.yaml --recommend
if [ $? -ne 0 ]; then
    echo "openapi.yaml is not valid"
    exit 1
fi

# Step 3: Generate Java client
# The /api/v2 schemas are the vcell-api-dto records themselves (docs/api-style-guide.md §2.1 rule 6,
# §2.2): every schema in the spec whose name is a top-level type of vcell-api-dto is mapped onto that
# type, so the generator emits no Java model for it. The list is derived from the module, never kept
# by hand.
dtoMappings=""
dtoRoot="${parentDir}/vcell-api-dto/src/main/java"
while IFS= read -r src; do
    name="$(basename "${src}" .java)"
    fqcn="$(echo "${src#"${dtoRoot}/"}" | sed -e 's/\.java$//' -e 's#/#.#g')"
    if grep -qE '^public @interface ' "${src}"; then
        continue   # an annotation (org.vcell.api.dto.Float64 marks components; its schema is mapped below)
    fi
    if grep -qE "^    ${name}:\$" "${scriptDir}/openapi.yaml"; then
        dtoMappings="${dtoMappings:+${dtoMappings},}${name}=${fqcn}"
    fi
done < <(find "${dtoRoot}" -name '*.java' ! -name 'package-info.java' | sort)
echo "==> Java client: schemas mapped onto vcell-api-dto: ${dtoMappings:-<none>}"
# Float64 and Float64OrNull (docs/api-style-guide.md §2.3, §2.5 rules 3-4): a double, or "NaN"/"Infinity"/"-Infinity"
# (or null). Java maps both onto Double (Jackson reads the strings as NaN and the infinities); Python onto float
# (pydantic reads the strings too; tools/float64-nullable-fix.py makes Float64OrNull Optional[float]); TypeScript onto
# the hand-written types in model/float64.ts and model/float64-or-null.ts (in webapp-ng's .openapi-generator-ignore).
float64Java="Float64=java.lang.Double,Float64OrNull=java.lang.Double"
dtoMappingArgs=(--schema-mappings "${dtoMappings:+${dtoMappings},}${float64Java}" --import-mappings "${dtoMappings:+${dtoMappings},}${float64Java}")

echo "==> Generating Java client (vcell-restclient)..."
docker run --rm -v "${parentDir}:/vcell" \
    ${generatorCliImage} \
    generate \
    -g java \
    -i /vcell/tools/openapi.yaml \
    -o /vcell/vcell-restclient \
    -c /vcell/tools/java-config.yaml \
    "${dtoMappingArgs[@]}"

# Apply patch for FieldDataResourceApi
pushd "${parentDir}" > /dev/null || { echo "Failed to cd to ${parentDir}"; exit 1; }
if ! git apply "${scriptDir}/FieldDataResourceApi.patch"; then
    echo "Failed to apply FieldDataResourceApi.patch"
    exit 1
fi
popd > /dev/null || { echo "Failed to return to previous directory"; exit 1; }

# Step 4: Generate Python client
echo "==> Generating Python client (python-restclient)..."
docker run --rm -v "${parentDir}:/vcell" \
    ${generatorCliImage} generate \
    -g python \
    -i /vcell/tools/openapi.yaml \
    -o /vcell/python-restclient \
    -c /vcell/tools/python-config.yaml \
    --schema-mappings Float64=float,Float64OrNull=float --import-mappings Float64=float,Float64OrNull=float

# Apply Python import fixes
"${scriptDir}/python-fix.sh"

# Step 5: Generate TypeScript-Angular client
echo "==> Generating TypeScript-Angular client (webapp-ng)..."
docker run --rm -v "${parentDir}:/vcell" \
    ${generatorCliImage} generate \
    -g typescript-angular \
    -i /vcell/tools/openapi.yaml \
    -o /vcell/webapp-ng/src/app/core/modules/openapi \
    -c /vcell/tools/typescript-angular-config.yaml

# Float64OrNull in Python (docs/api-style-guide.md §2.5 rule 3): mapped onto float, which would refuse null
echo "==> Letting the Python client accept null where a Float64 may be missing..."
python3 "${scriptDir}/float64-nullable-fix.py" "${scriptDir}/openapi.yaml" "${parentDir}/python-restclient/vcell_client/models"

echo "==> Done. Verify downstream compilation with:"
echo "    mvn compile test-compile -pl vcell-rest -am"
