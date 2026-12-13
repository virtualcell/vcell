#!/usr/bin/env bash

#
# build_installers.sh must be run within Docker (see Dockerfile and docker-compose.yml in /vcell/docker/installers)
#

shopt -s -o nounset

# gather classpath (filenames only), Install4J will add the correct separator
compiler_vcellClasspathColonSep=`ls -m /vcellclient/vcell-client/target/maven-jars | tr -d '[:space:]' | tr ',' ':'`

cd /config

PATH=/installer/install4j10.0.5/bin:$PATH
INSTALL4JC=/installer/install4j10.0.5/bin/install4jc

#
# retrieve text secrets from file (docker-compose 'secrets' mounts these files in memory at runtime)
#
Install4J_product_key=`cat $Install4J_product_key_file`
winCodeSignKeystore_pswd=`cat $winCodeSignKeystore_pswdfile`
macCodeSignKeystore_pswd=`cat $macCodeSignKeystore_pswdfile`

#
# install Install4J product key (only really needed first time when running this Docker container)
#
$INSTALL4JC -L $Install4J_product_key

#
# Which install4j media (build ids) to generate. Defaults to all three supported platforms.
# Set BUILD_IDS to a subset (e.g. "349") to build a single installer per invocation, so the
# CD-sites workflow can fan the platforms out across parallel runners/containers. Each media is a
# separate install4jc process — the historical reason the builds were kept separate was to avoid
# random threading failures when building them concurrently in one install4j run.
#
BUILD_IDS="${BUILD_IDS:-349 652 105}"

#
# Per-site client feature gates (vmoptions -Dvcell.fieldViewer.enabled / -Dvcell.fenics.enabled /
# -Dvcell.desktop.dataV2.viewerData / -Dvcell.desktop.dataV2.nonSpatial / -Dvcell.desktop.dataV2.postProcessing /
# -Dvcell.desktop.eventsV2 / -Dvcell.desktop.errorReportsV2).
# generate_installers.sh passes the site's values; the Dockerfile and this fallback default each to its value
# before the gates were per-site (true, true, then false for the others), so a run that does not set them builds the
# same installer as before.
# Never let one reach install4jc empty: an empty -D value would ship "-Dvcell.fenics.enabled=".
#
compiler_fieldViewerEnabled="${compiler_fieldViewerEnabled:-true}"
compiler_fenicsEnabled="${compiler_fenicsEnabled:-true}"
compiler_dataV2ViewerDataEnabled="${compiler_dataV2ViewerDataEnabled:-false}"
compiler_dataV2NonSpatialEnabled="${compiler_dataV2NonSpatialEnabled:-false}"
compiler_dataV2PostProcessingEnabled="${compiler_dataV2PostProcessingEnabled:-false}"
compiler_eventsV2Enabled="${compiler_eventsV2Enabled:-false}"
# the connection's user from /api/v2/users/me, the legacy token on demand (-Dvcell.desktop.identityV2): off unless the site turns it on
compiler_identityV2Enabled="${compiler_identityV2Enabled:-false}"
# exports over API v2 (-Dvcell.desktop.dataV2.exports): off unless the site turns it on
compiler_dataV2ExportsEnabled="${compiler_dataV2ExportsEnabled:-false}"
# time series over API v2 (-Dvcell.desktop.dataV2.timeSeries): off unless the site turns it on
compiler_timeSeriesV2Enabled="${compiler_timeSeriesV2Enabled:-false}"
# error reports to /api/v2 (-Dvcell.desktop.errorReportsV2): off unless the site turns it on
compiler_errorReportsV2Enabled="${compiler_errorReportsV2Enabled:-false}"
# the dictionary over API v2 (-Dvcell.desktop.dictionaryV2): off unless the site turns it on
compiler_dictionaryV2Enabled="${compiler_dictionaryV2Enabled:-false}"
echo "client feature gates: fieldViewerEnabled=$compiler_fieldViewerEnabled fenicsEnabled=$compiler_fenicsEnabled dataV2ViewerDataEnabled=$compiler_dataV2ViewerDataEnabled dataV2NonSpatialEnabled=$compiler_dataV2NonSpatialEnabled timeSeriesV2Enabled=$compiler_timeSeriesV2Enabled eventsV2Enabled=$compiler_eventsV2Enabled identityV2Enabled=$compiler_identityV2Enabled errorReportsV2Enabled=$compiler_errorReportsV2Enabled dataV2ExportsEnabled=$compiler_dataV2ExportsEnabled dictionaryV2Enabled=$compiler_dictionaryV2Enabled dataV2PostProcessingEnabled=$compiler_dataV2PostProcessingEnabled"

# map install4j build id -> platform suffix used in the updates_<suffix>.xml fragment name
media_suffix() {
	case "$1" in
		349) echo win64   ;;   # Windows 64-bit
		652) echo linux64 ;;   # Linux 64-bit
		105) echo mac64   ;;   # macOS 64-bit
		*)   echo "" ;;
	esac
}

for build_id in $BUILD_IDS; do
	suffix=$(media_suffix "$build_id")
	if [ -z "$suffix" ]; then
		echo "build_installers.sh: unknown install4j build id '$build_id'" >&2
		exit 1
	fi

	echo "Generating installer for build id $build_id ($suffix)"
	$INSTALL4JC \
		-b "$build_id" \
		--win-keystore-password=$winCodeSignKeystore_pswd \
		--mac-keystore-password=$macCodeSignKeystore_pswd \
		-D \
vcellIcnsFile=/config/icons/vcell.icns,\
outputDir=/outputdir,\
mavenRootDir=/vcellclient,\
macKeystore=$macCodeSignKeystore_p12,\
winKeystore=$winCodeSignKeystore_pfx,\
applicationId=$compiler_applicationId,\
SoftwareVersionString=$compiler_softwareVersionString,\
Site=$compiler_Site,\
vcellVersion=$compiler_vcellVersion,\
vcellBuild=$compiler_vcellBuild,\
updateSiteBaseUrl=$compiler_updateSiteBaseUrl,\
rmiHosts=$compiler_rmiHosts,\
serverPrefixV0=$compiler_serverPrefixV0,\
serverPrefixV1=$compiler_serverPrefixV1,\
bioformatsJarFile=$compiler_bioformatsJarFile,\
bioformatsJarDownloadURL=$compiler_bioformatsJarDownloadURL,\
fieldViewerEnabled=$compiler_fieldViewerEnabled,\
fenicsEnabled=$compiler_fenicsEnabled,\
dataV2ViewerDataEnabled=$compiler_dataV2ViewerDataEnabled,\
dataV2NonSpatialEnabled=$compiler_dataV2NonSpatialEnabled,\
dataV2PostProcessingEnabled=$compiler_dataV2PostProcessingEnabled,\
eventsV2Enabled=$compiler_eventsV2Enabled,\
identityV2Enabled=$compiler_identityV2Enabled,\
dataV2ExportsEnabled=$compiler_dataV2ExportsEnabled,\
timeSeriesV2Enabled=$compiler_timeSeriesV2Enabled,\
errorReportsV2Enabled=$compiler_errorReportsV2Enabled,\
dictionaryV2Enabled=$compiler_dictionaryV2Enabled,\
vcellClasspathColonSep=$compiler_vcellClasspathColonSep\
		VCell.install4j

	mv /outputdir/updates.xml "/outputdir/updates_${suffix}.xml"
done

#
# Reconstruct the combined updates.xml (used by the VCell client to detect if an update is needed)
# only when all three per-platform fragments are present, i.e. a full single-container build. When
# BUILD_IDS is a subset (parallel/sharded build), the fan-in CD job runs combine_updates.sh after
# gathering every platform's fragment.
#
if [ -f /outputdir/updates_win64.xml ] && [ -f /outputdir/updates_linux64.xml ] && \
   [ -f /outputdir/updates_mac64.xml ]; then
	/config/combine_updates.sh /outputdir
fi
