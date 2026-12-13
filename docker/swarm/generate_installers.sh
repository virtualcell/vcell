#!/usr/bin/env bash

shopt -s -o nounset

show_help() {
  echo "Generates client installers for multiple platforms "
  echo "   runs vcell-clientgen Docker container from VCell Build "
  echo "   containing all vcell artifacts and Install4J software"
  echo ""
  echo "usage: generate_clients.sh [OPTIONS] config-file"
  echo ""
  echo "    config-file           config file for deployment containing all vcell client deployment settings"
  echo ""
  echo "  [OPTIONS]"
  echo "    -h | --help           show this message"
  echo ""
  exit 1
}

if [[ $# -lt 1 ]] ; then
    show_help
fi

while :; do
  case $1 in
    -h|--help)
      show_help
      exit
      ;;
    -?*)
      printf 'ERROR: Unknown option: %s\n' "$1" >&2
      echo ""
      show_help
      ;;
    *)               # Default case: No more options, so break out of the loop.
      break
  esac
  shift
done

if [[ $# -lt 1 ]] ; then
    show_help
fi


mkdir -p ./generated_installers
# remove old installers
if [ -e "./generated_installers" ]; then
	cmd="rm -f ./generated_installers/*"
	echo "$cmd"
	$cmd
fi


local_config_file=$1
echo "reading configuration from $local_config_file"

VCELL_SITE_CAMEL=$(grep VCELL_SITE_CAMEL "$local_config_file" | cut -d"=" -f2)
VCELL_VERSION_NUMBER=$(grep VCELL_VERSION_NUMBER "$local_config_file" | cut -d"=" -f2)
VCELL_BUILD_NUMBER=$(grep VCELL_BUILD_NUMBER "$local_config_file" | cut -d"=" -f2)
VCELL_VERSION=$(grep VCELL_VERSION\= "$local_config_file" | cut -d"=" -f2)

VCELL_UPDATE_SITE=$(grep VCELL_UPDATE_SITE "$local_config_file" | cut -d"=" -f2)
VCELL_API_HOST_EXTERNAL=$(grep VCELL_API_HOST_EXTERNAL "$local_config_file" | cut -d"=" -f2)
VCELL_API_PORT_EXTERNAL=$(grep VCELL_API_PORT_EXTERNAL "$local_config_file" | cut -d"=" -f2)
VCELL_API_PREFIX_V0=$(grep VCELL_API_PREFIX_V0 "$local_config_file" | cut -d"=" -f2)
VCELL_API_PREFIX_V1=$(grep VCELL_API_PREFIX_V1 "$local_config_file" | cut -d"=" -f2)
VCELL_BIOFORMATS_JAR_FILE=$(grep VCELL_BIOFORMATS_JAR_FILE "$local_config_file" | cut -d"=" -f2)
VCELL_BIOFORMATS_JAR_URL=$(grep VCELL_BIOFORMATS_JAR_URL "$local_config_file" | cut -d"=" -f2)
VCELL_CLIENT_APPID=$(grep VCELL_CLIENT_APPID "$local_config_file" | cut -d"=" -f2)

# Per-site client feature gates; the per-site values are set in serverconfig-uch.sh. A config file
# written before a gate existed has no such key: fall back to that gate's behaviour in those releases
# (true for the field viewer and FEniCSx, false for the 3D viewer's data, non-spatial results and time series over
# /api/v2 and for the events, identity and
# error-report and dictionary switches), never to an empty
# string, which would ship an empty -Dvcell.*= in the vmoptions.
read_gate() {
  local value
  value=$(grep "^$1=" "$local_config_file" | tail -1 | cut -d"=" -f2 | tr -d '[:space:]')
  value="${value:-${2:-true}}"
  case "$value" in
    true|false) echo "$value" ;;
    *) printf 'ERROR: %s=%s in %s (expected true or false)\n' "$1" "$value" "$local_config_file" >&2; exit 1 ;;
  esac
}
VCELL_FIELDVIEWER_ENABLED=$(read_gate VCELL_FIELDVIEWER_ENABLED) || exit 1
VCELL_FENICS_ENABLED=$(read_gate VCELL_FENICS_ENABLED) || exit 1
VCELL_DATAV2_VIEWERDATA_ENABLED=$(read_gate VCELL_DATAV2_VIEWERDATA_ENABLED false) || exit 1
VCELL_DATAV2_NONSPATIAL_ENABLED=$(read_gate VCELL_DATAV2_NONSPATIAL_ENABLED false) || exit 1
VCELL_DATAV2_POSTPROCESSING_ENABLED=$(read_gate VCELL_DATAV2_POSTPROCESSING_ENABLED false) || exit 1
VCELL_EVENTS_V2_ENABLED=$(read_gate VCELL_EVENTS_V2_ENABLED false) || exit 1
VCELL_IDENTITY_V2_ENABLED=$(read_gate VCELL_IDENTITY_V2_ENABLED false) || exit 1
# new in 8.3 (exports over API v2): off unless the site's config turns it on
VCELL_DATAV2_EXPORTS_ENABLED=$(read_gate VCELL_DATAV2_EXPORTS_ENABLED false) || exit 1
# new in 8.3 (time series over API v2): off unless the site's config turns it on
VCELL_TIMESERIES_V2_ENABLED=$(read_gate VCELL_TIMESERIES_V2_ENABLED false) || exit 1
VCELL_ERRORREPORTS_V2_ENABLED=$(read_gate VCELL_ERRORREPORTS_V2_ENABLED false) || exit 1
VCELL_DICTIONARY_V2_ENABLED=$(read_gate VCELL_DICTIONARY_V2_ENABLED false) || exit 1
echo "client feature gates: VCELL_FIELDVIEWER_ENABLED=$VCELL_FIELDVIEWER_ENABLED VCELL_FENICS_ENABLED=$VCELL_FENICS_ENABLED VCELL_DATAV2_VIEWERDATA_ENABLED=$VCELL_DATAV2_VIEWERDATA_ENABLED VCELL_DATAV2_NONSPATIAL_ENABLED=$VCELL_DATAV2_NONSPATIAL_ENABLED VCELL_TIMESERIES_V2_ENABLED=$VCELL_TIMESERIES_V2_ENABLED VCELL_EVENTS_V2_ENABLED=$VCELL_EVENTS_V2_ENABLED VCELL_IDENTITY_V2_ENABLED=$VCELL_IDENTITY_V2_ENABLED VCELL_ERRORREPORTS_V2_ENABLED=$VCELL_ERRORREPORTS_V2_ENABLED VCELL_DATAV2_EXPORTS_ENABLED=$VCELL_DATAV2_EXPORTS_ENABLED VCELL_DICTIONARY_V2_ENABLED=$VCELL_DICTIONARY_V2_ENABLED VCELL_DATAV2_POSTPROCESSING_ENABLED=$VCELL_DATAV2_POSTPROCESSING_ENABLED"

VCELL_REPO_NAMESPACE=$(grep VCELL_REPO_NAMESPACE "$local_config_file" | cut -d"=" -f2)
VCELL_TAG=$(grep VCELL_TAG "$local_config_file" | cut -d"=" -f2)

# The clientgen image is pulled by its friendly version tag (version.build), which CI-full's
# tag-and-push publishes deterministically. VCELL_TAG (a git short SHA) is NOT used here: the build
# and deploy runners can abbreviate the SHA to different lengths, causing "manifest unknown".
CLIENTGEN_TAG="${VCELL_VERSION_NUMBER}.${VCELL_BUILD_NUMBER}"

VCELL_DEPLOY_SECRETS_DIR=$(grep VCELL_DEPLOY_SECRETS_DIR "$local_config_file" | cut -d"=" -f2)

# which install4j media (build ids) to generate; default = all three platforms. The CD-sites
# workflow sets this to a single id per matrix job so each installer builds on its own runner.
BUILD_IDS="${BUILD_IDS:-349 652 105}"

echo "sudo docker run --rm ... ${VCELL_REPO_NAMESPACE}/vcell-clientgen:${CLIENTGEN_TAG}"

echo "sudo docker run --rm \\"
echo "    -e BUILD_IDS=\"$BUILD_IDS\" \\"
echo "    -e INSTALL4J_ADD_VM_PARAMS \\"
echo "    -e compiler_updateSiteBaseUrl=$VCELL_UPDATE_SITE \\"
echo "    -e compiler_Site=$VCELL_SITE_CAMEL \\"
echo "    -e compiler_vcellVersion=$VCELL_VERSION_NUMBER \\"
echo "    -e compiler_vcellBuild=$VCELL_BUILD_NUMBER \\"
echo "    -e compiler_softwareVersionString=$VCELL_VERSION \\"
echo "    -e compiler_rmiHosts=${VCELL_API_HOST_EXTERNAL}:$VCELL_API_PORT_EXTERNAL \\"
echo "    -e compiler_serverPrefixV0=$VCELL_API_PREFIX_V0 \\"
echo "    -e compiler_serverPrefixV1=$VCELL_API_PREFIX_V1 \\"
echo "    -e compiler_bioformatsJarFile=$VCELL_BIOFORMATS_JAR_FILE \\"
echo "    -e compiler_bioformatsJarDownloadURL=$VCELL_BIOFORMATS_JAR_URL \\"
echo "    -e compiler_applicationId=$VCELL_CLIENT_APPID \\"
echo "    -e compiler_fieldViewerEnabled=$VCELL_FIELDVIEWER_ENABLED \\"
echo "    -e compiler_fenicsEnabled=$VCELL_FENICS_ENABLED \\"
echo "    -e compiler_dataV2ViewerDataEnabled=$VCELL_DATAV2_VIEWERDATA_ENABLED \\"
echo "    -e compiler_dataV2NonSpatialEnabled=$VCELL_DATAV2_NONSPATIAL_ENABLED \\"
echo "    -e compiler_dataV2PostProcessingEnabled=$VCELL_DATAV2_POSTPROCESSING_ENABLED \\"
echo "    -e compiler_eventsV2Enabled=$VCELL_EVENTS_V2_ENABLED \\"
echo "    -e compiler_identityV2Enabled=$VCELL_IDENTITY_V2_ENABLED \\"
echo "    -e compiler_dataV2ExportsEnabled=$VCELL_DATAV2_EXPORTS_ENABLED \\"
echo "    -e compiler_timeSeriesV2Enabled=$VCELL_TIMESERIES_V2_ENABLED \\"
echo "    -e compiler_errorReportsV2Enabled=$VCELL_ERRORREPORTS_V2_ENABLED \\"
echo "    -e compiler_dictionaryV2Enabled=$VCELL_DICTIONARY_V2_ENABLED \\"
echo "    -e winCodeSignKeystore_pfx=/buildsecrets/VCELL_UCONN_MS_2017.pfx \\"
echo "    -e winCodeSignKeystore_pswdfile=/buildsecrets/VCELL_UCONN_MS_2017_pswd.txt \\"
echo "    -e macCodeSignKeystore_p12=/buildsecrets/Apple_Dev_Id_Certificate_exp_20270924.p12 \\"
echo "    -e macCodeSignKeystore_pswdfile=/buildsecrets/Apple_Dev_Id_Certificate_exp_20270924_pswd.txt \\"
echo "    -e Install4J_product_key_file=/buildsecrets/Install4J_product_key_10.txt \\"
echo "    -v $PWD/generated_installers:/outputdir \\"
echo "    -v ${VCELL_DEPLOY_SECRETS_DIR}:/buildsecrets \\"
echo "    ${VCELL_REPO_NAMESPACE}/vcell-clientgen:${CLIENTGEN_TAG}"



# INSTALL4J_ADD_VM_PARAMS (optional) carries -Dinstall4j.githubToken=... from CD-sites, so install4j's
# GitHub lookup of the Corretto JRE versions is authenticated. Forwarded by name, never by value: the
# command line above is echoed into the build log.
if ! sudo --preserve-env=INSTALL4J_ADD_VM_PARAMS docker run --rm \
    -e BUILD_IDS="$BUILD_IDS" \
    -e INSTALL4J_ADD_VM_PARAMS \
    -e compiler_updateSiteBaseUrl="$VCELL_UPDATE_SITE" \
    -e compiler_Site="$VCELL_SITE_CAMEL" \
    -e compiler_vcellVersion="$VCELL_VERSION_NUMBER" \
    -e compiler_vcellBuild="$VCELL_BUILD_NUMBER" \
    -e compiler_softwareVersionString="$VCELL_VERSION" \
    -e compiler_rmiHosts="${VCELL_API_HOST_EXTERNAL}:$VCELL_API_PORT_EXTERNAL" \
    -e compiler_serverPrefixV0="$VCELL_API_PREFIX_V0" \
    -e compiler_serverPrefixV1="$VCELL_API_PREFIX_V1" \
    -e compiler_bioformatsJarFile="$VCELL_BIOFORMATS_JAR_FILE" \
    -e compiler_bioformatsJarDownloadURL="$VCELL_BIOFORMATS_JAR_URL" \
    -e compiler_applicationId="$VCELL_CLIENT_APPID" \
    -e compiler_fieldViewerEnabled="$VCELL_FIELDVIEWER_ENABLED" \
    -e compiler_fenicsEnabled="$VCELL_FENICS_ENABLED" \
    -e compiler_dataV2ViewerDataEnabled="$VCELL_DATAV2_VIEWERDATA_ENABLED" \
    -e compiler_dataV2NonSpatialEnabled="$VCELL_DATAV2_NONSPATIAL_ENABLED" \
    -e compiler_dataV2PostProcessingEnabled="$VCELL_DATAV2_POSTPROCESSING_ENABLED" \
    -e compiler_eventsV2Enabled="$VCELL_EVENTS_V2_ENABLED" \
    -e compiler_identityV2Enabled="$VCELL_IDENTITY_V2_ENABLED" \
    -e compiler_dataV2ExportsEnabled="$VCELL_DATAV2_EXPORTS_ENABLED" \
    -e compiler_timeSeriesV2Enabled="$VCELL_TIMESERIES_V2_ENABLED" \
    -e compiler_errorReportsV2Enabled="$VCELL_ERRORREPORTS_V2_ENABLED" \
    -e compiler_dictionaryV2Enabled="$VCELL_DICTIONARY_V2_ENABLED" \
    -e winCodeSignKeystore_pfx=/buildsecrets/VCELL_UCONN_MS_2017.pfx \
    -e winCodeSignKeystore_pswdfile=/buildsecrets/VCELL_UCONN_MS_2017_pswd.txt \
    -e macCodeSignKeystore_p12=/buildsecrets/Apple_Dev_Id_Certificate_exp_20270924.p12 \
    -e macCodeSignKeystore_pswdfile=/buildsecrets/Apple_Dev_Id_Certificate_exp_20270924_pswd.txt \
    -e Install4J_product_key_file=/buildsecrets/Install4J_product_key_10.txt \
    -v "$PWD"/generated_installers:/outputdir \
    -v "${VCELL_DEPLOY_SECRETS_DIR}":/buildsecrets \
    "${VCELL_REPO_NAMESPACE}/vcell-clientgen":"${CLIENTGEN_TAG}";
then
    echo "docker run failed while generating clients"
    exit 1
fi
