#!/usr/bin/env bash

shopt -s -o nounset

if [ "$#" -ne 6 ]; then
    echo "usage: config.sh SITE (REPO/NAMESPACE | NAMESPACE) TAG VCELL_VERSION_NUMBER VCELL_BUILD_NUMBER OUTPUTFILE"
    exit 1
fi

_site=$1
_repo=$2
_tag=$3
_version_number=$4
_build_number=$5
_outputfile=$6

echo "args: | $1 | $2 | $3 | $4 | $5 | $6 |"

_site_lower=$(echo "$_site" | tr '[:upper:]' '[:lower:]')
_site_upper=$(echo "$_site" | tr '[:lower:]' '[:upper:]')
_site_camel="${_site_upper:0:1}${_site_lower:1:100}"


VCELL_SITE="${_site_upper}"
VCELL_REPO_NAMESPACE=$_repo
VCELL_TAG=$_tag
VCELL_VERSION_NUMBER=$_version_number
VCELL_BUILD_NUMBER=$_build_number
#SLURM parameter values
vcell_slurm_partition=vcell
vcell_slurm_reservation=
vcell_slurm_qos=vcell
vcell_slurm_partition_pu=vcellpu
vcell_slurm_reservation_pu=vcellpu
vcell_slurm_qos_pu=vcellpu

#
# Desktop client feature gates, baked into the installers' vmoptions (generate_installers.sh ->
# install4j compiler variables fieldViewerEnabled / fenicsEnabled):
#   VCELL_FIELDVIEWER_ENABLED -> -Dvcell.fieldViewer.enabled  (browser 3D field viewer, "View in 3D")
#   VCELL_FENICS_ENABLED      -> -Dvcell.fenics.enabled       (FEniCSx solver in the solver list)
#   VCELL_DATAV2_VIEWERDATA_ENABLED -> -Dvcell.desktop.dataV2.viewerData  (the 3D viewer's data over /api/v2)
#   VCELL_DATAV2_NONSPATIAL_ENABLED -> -Dvcell.desktop.dataV2.nonSpatial  (non-spatial results over /api/v2)
#   VCELL_DATAV2_POSTPROCESSING_ENABLED -> -Dvcell.desktop.dataV2.postProcessing  (post-processing results over /api/v2)
#   VCELL_EVENTS_V2_ENABLED   -> -Dvcell.desktop.eventsV2     (signed-in events from /api/v2 only; v0 /events on demand)
#   VCELL_IDENTITY_V2_ENABLED -> -Dvcell.desktop.identityV2   (the connection's user from /api/v2/users/me; legacy token on demand)
#   VCELL_DATAV2_EXPORTS_ENABLED -> -Dvcell.desktop.dataV2.exports  (tables and volumes exported over /api/v2/data/exports, not RPC)
#   VCELL_TIMESERIES_V2_ENABLED -> -Dvcell.desktop.dataV2.timeSeries (time plots, region statistics and line
#                                  scans over API v2; docs/api-v2-time-series-design.md §6)
#   VCELL_ERRORREPORTS_V2_ENABLED   -> -Dvcell.desktop.errorReportsV2  (error reports to /api/v2/support/error-reports)
#   VCELL_DICTIONARY_V2_ENABLED -> -Dvcell.desktop.dictionaryV2 (the species and reaction dictionary over API v2;
#                                  docs/api-v2-database-families-design.md §2.9)
# The field viewer and FEniCSx are on for every site, prod included (team decision 2026-12-07: both go live
# on prod at the Jan 5, 2027 cutover). The 3D viewer's data over /api/v2 is on for dev and stage and OFF for
# prod: prod is decided at the Dec 29 release candidate, after a soak on dev (lead architect, 2026-12-09).
# Non-spatial results over /api/v2 (NS-6) likewise: on for dev and stage, OFF for prod until the release
# candidate decides.
# The events switch (EV-1, docs/api-v2-identity-events-design.md §5.3): on for every site, prod included (lead
# architect, 2026-12-18), so desktops stop polling v0 /events; off is the fallback (v0 /events polled every 3 s
# and the heartbeat, as before).
# The identity switch (G8/G9, docs/api-v2-identity-events-design.md §6) likewise: on for dev and stage, OFF for prod
# until the release candidate decides; off is the fallback (the legacy token at connect, getSpecialUsers over RPC).
# Time series over /api/v2 is on for dev and stage (ALPHA, TEST; stage per the lead architect, 2026-12-10)
# and OFF for prod until the lead architect turns it on (design §0.1 (a)).
# Post-processing results over /api/v2 (PP-7) likewise: on for dev and stage, OFF for prod until the server has
# been on dev in a release and Dec 22-26 decides prod's default (lead architect, 2026-12-10).
# Error reports to /api/v2 (CD-118, lead architect 2026-12-10) likewise: on for dev and stage, OFF for prod
# (which keeps v0's /contactus) until the release candidate decides.
# Exports over /api/v2 (exports design §6): on for dev only; OFF for stage and prod until the endpoints and the
# export mount are on there, decided with the prod default Dec 22-26 (Jim, 2026-12-11).
# The dictionary over /api/v2 is on for dev and stage (ALPHA, TEST) and OFF for prod until the lead architect
# turns it on (plan D-21, amended 2026-12-10; RPC is its off position).
# The REL case sets all eleven explicitly so prod's values stay visible and act as a kill switch: to turn one
# off (or on) for prod, change it there, then build and publish rel installers.
#
_client_fieldviewer_enabled=true
_client_fenics_enabled=true
_client_datav2_viewerdata_enabled=true
_client_datav2_nonspatial_enabled=true
_client_datav2_postprocessing_enabled=true
_client_events_v2_enabled=true
_client_identity_v2_enabled=true
_client_datav2_exports_enabled=true
_client_timeseries_v2_enabled=false
_client_errorreports_v2_enabled=true
_client_dictionary_v2_enabled=false

case $VCELL_SITE in
	REL)
		_site_port_offset=0
		# prod installers ship with the 3D field viewer and FEniCSx on (2026-12-07); set false to turn one off
		_client_fieldviewer_enabled=true; _client_fenics_enabled=true
		# the 3D viewer's data over /api/v2: off for prod until the Dec 29 release candidate decides (2026-12-09)
		_client_datav2_viewerdata_enabled=false
		# non-spatial results over /api/v2: off for prod until the Dec 29 release candidate decides (NS-6, 2026-12-09)
		_client_datav2_nonspatial_enabled=false
		# post-processing results over /api/v2: off for prod until Dec 22-26 decides (PP-7, 2026-12-10)
		_client_datav2_postprocessing_enabled=false
		# signed-in events from /api/v2 only (EV-1): on for prod (lead architect, 2026-12-18); v0 /events is read
		# only on demand, while an export or time series still goes to RPC. Set false to fall back.
		_client_events_v2_enabled=true
		# the user from /api/v2/users/me, the legacy token on demand (G8/G9): off for prod until the Dec 29 release candidate decides (2026-12-10)
		_client_identity_v2_enabled=false
		# exports over /api/v2 (exports design §6): off for prod until the prod decision, Dec 22-26 (Jim, 2026-12-11)
		_client_datav2_exports_enabled=false
		# time series over /api/v2: off for prod until the lead architect turns it on (design §0.1 (a))
		_client_timeseries_v2_enabled=false
		# error reports to /api/v2: off for prod until the Dec 29 release candidate decides (CD-118, 2026-12-10)
		_client_errorreports_v2_enabled=false
		# the dictionary over /api/v2: off for prod until the lead architect turns it on (D-21, 2026-12-10)
		_client_dictionary_v2_enabled=false
		VCELL_API_HOST_EXTERNAL=vcell.cam.uchc.edu
		VCELL_S3_EXPORT_BASEURL=https://vcell.cam.uchc.edu
		VCELL_API_PORT_EXTERNAL=443
		VCELL_API_PREFIX_V0="/api/v0"
		VCELL_API_PREFIX_V1="/api/v1"
		_applicationId="1471-8022-1038-5553"
		;;
	ALPHA)
		_site_port_offset=2
		_client_timeseries_v2_enabled=true
		_client_dictionary_v2_enabled=true
		VCELL_API_HOST_EXTERNAL=vcell-dev.cam.uchc.edu
		VCELL_S3_EXPORT_BASEURL=https://vcell-dev.cam.uchc.edu
		VCELL_API_PORT_EXTERNAL=443
		VCELL_API_PREFIX_V0="/api/v0"
		VCELL_API_PREFIX_V1="/api/v1"
		_applicationId="1471-8022-1038-5554"
		;;
	TEST)
		_site_port_offset=3
		# time series over /api/v2: on for stage (lead architect, 2026-12-10)
		_client_timeseries_v2_enabled=true
		# exports over /api/v2: off for stage until its endpoints and export mount are on, with the prod default
		# (Jim, 2026-12-11; decided Dec 22-26)
		_client_datav2_exports_enabled=false
		# the dictionary over /api/v2: on for stage
		_client_dictionary_v2_enabled=true
		# VCELL_API_PORT_EXTERNAL=8081
		VCELL_API_HOST_EXTERNAL=vcell-stage.cam.uchc.edu
		VCELL_S3_EXPORT_BASEURL=https://vcell-stage.cam.uchc.edu
		VCELL_API_PORT_EXTERNAL=443
		VCELL_API_PREFIX_V0="/api/v0"
		VCELL_API_PREFIX_V1="/api/v1"
		_applicationId="1471-8022-1038-5555"
		;;
	*)
		printf 'ERROR: Unknown site: %s\n' "$1" >&2
		;;
esac

VCELL_DB_URL="jdbc:oracle:thin:@vcell-oracle.cam.uchc.edu:1521/ORCLPDB1"
VCELL_DB_DRIVER="oracle.jdbc.driver.OracleDriver"
VCELL_DB_USER="vcell"
VCELL_DEBUG_PORT_BASE=5000
VCELL_JMS_SIM_HOST_EXTERNAL=$VCELL_API_HOST_EXTERNAL
VCELL_MONGO_HOST_EXTERNAL=$VCELL_API_HOST_EXTERNAL
VCELL_BATCH_HOST="hpc-ext-1.cam.uchc.edu,hpc-ext-2.cam.uchc.edu,hpc-ext-3.cam.uchc.edu,hpc-ext-4.cam.uchc.edu"
#VCELL_BATCH_HOST=vcell-service.cam.uchc.edu
VCELL_SLURM_CMD_SBATCH=sbatch
VCELL_SLURM_CMD_SACCT=sacct
VCELL_SLURM_CMD_SQUEUE=squeue
VCELL_SLURM_CMD_SCANCEL=scancel
VCELL_SLURM_PARTITION=$vcell_slurm_partition
VCELL_SLURM_RESERVATION=$vcell_slurm_reservation
VCELL_SLURM_QOS=$vcell_slurm_qos
VCELL_SLURM_PARTITION_PU=$vcell_slurm_partition_pu
VCELL_SLURM_RESERVATION_PU=$vcell_slurm_reservation_pu
VCELL_SLURM_QOS_PU=$vcell_slurm_qos_pu
VCELL_SLURM_TMPDIR=/scratch/vcell
VCELL_SLURM_LOCAL_SINGULARITY_DIR=/local/singularityImages
VCELL_SLURM_CENTRAL_SINGULARITY_DIR=/share/apps/vcell3/singularityImages
VCELL_SLURM_SINGULARITY_MODULE_NAME=singularity/vcell-3.10.0
VCELL_SLURM_MODULES_INIT=/usr/share/Modules/init/bash
VCELL_SLURM_MODULEPATH=/isg/shared/modulefiles:/tgcapps/modulefiles

VCELL_JMS_SIM_PORT_EXTERNAL=$((61616 + _site_port_offset))
VCELL_JMS_SIM_RESTPORT_EXTERNAL=$((8161 + _site_port_offset))
VCELL_MONGO_PORT_EXTERNAL=$((27017 + _site_port_offset))
VCELL_HTC_NODELIST=
VCELL_BATCH_DOCKER_IMAGE="${VCELL_REPO_NAMESPACE}/vcell-batch:${VCELL_TAG}"
VCELL_BATCH_SINGULARITY_FILENAME="${VCELL_BATCH_DOCKER_IMAGE//[\/:]/_}.img"
VCELL_BATCH_SINGULARITY_IMAGE_EXTERNAL="${VCELL_SLURM_LOCAL_SINGULARITY_DIR}/${VCELL_BATCH_SINGULARITY_FILENAME}"
VCELL_OPT_DOCKER_IMAGE="${VCELL_REPO_NAMESPACE}/vcell-opt:${VCELL_TAG}"
VCELL_OPT_SINGULARITY_FILENAME="${VCELL_OPT_DOCKER_IMAGE//[\/:]/_}.img"
VCELL_OPT_SINGULARITY_IMAGE_EXTERNAL="${VCELL_SLURM_LOCAL_SINGULARITY_DIR}/${VCELL_OPT_SINGULARITY_FILENAME}"
VCELL_SMTP_HOSTNAME=vdsmtp.cam.uchc.edu
VCELL_SMTP_PORT=25
VCELL_SMTP_EMAILADDRESS=VCell_Support@uchc.edu
VCELL_EXPORT_BASEURL=http://vcell.org/export/
VCELL_EXPORTDIR_HOST=/opt/vcelldata/export/
VCELL_MAX_JOBS_PER_SCAN=100
VCELL_MAX_ODE_JOBS_PER_USER=100
VCELL_MAX_PDE_JOBS_PER_USER=40
VCELL_SSH_CMD_TIMEOUT=10000
VCELL_SSH_CMD_RESTORE_TIMEOUT=5

#
# write out the environment file to be for:
# 1. deployment actions (e.g. deploy-installers.sh)
# 2. runtime environment for the docker stack run command (kubernetes uses ConfigMaps in vcell-fluxcd repo), what about VCell Installers?
#
cat <<EOF >"$_outputfile"
VCELL_API_HOST_EXTERNAL=$VCELL_API_HOST_EXTERNAL
VCELL_API_PORT_EXTERNAL=$VCELL_API_PORT_EXTERNAL
VCELL_API_PREFIX_V0=$VCELL_API_PREFIX_V0
VCELL_API_PREFIX_V1=$VCELL_API_PREFIX_V1
VCELL_BATCH_DOCKER_IMAGE=$VCELL_BATCH_DOCKER_IMAGE
VCELL_BATCH_HOST=$VCELL_BATCH_HOST
VCELL_BATCH_SINGULARITY_FILENAME=$VCELL_BATCH_SINGULARITY_FILENAME
VCELL_BATCH_SINGULARITY_IMAGE_EXTERNAL=$VCELL_BATCH_SINGULARITY_IMAGE_EXTERNAL
VCELL_BATCH_USER=vcell
VCELL_BIOFORMATS_JAR_FILE=vcell-bioformats-0.0.9-jar-with-dependencies.jar
VCELL_BIOFORMATS_JAR_URL=http://vcell.org/webstart/vcell-bioformats-0.0.9-jar-with-dependencies.jar
VCELL_BUILD_NUMBER=$VCELL_BUILD_NUMBER
VCELL_CLIENT_APPID=${_applicationId}
VCELL_DB_DRIVER=$VCELL_DB_DRIVER
VCELL_DB_URL=$VCELL_DB_URL
VCELL_DB_USER=$VCELL_DB_USER
VCELL_DEBUG_PORT_VCELL_API=$((VCELL_DEBUG_PORT_BASE+1))
VCELL_DEBUG_PORT_VCELL_DATA=$((VCELL_DEBUG_PORT_BASE+2))
VCELL_DEBUG_PORT_VCELL_DB=$((VCELL_DEBUG_PORT_BASE+3))
VCELL_DEBUG_PORT_VCELL_SCHED=$((VCELL_DEBUG_PORT_BASE+4))
VCELL_DEBUG_PORT_VCELL_SUBMIT=$((VCELL_DEBUG_PORT_BASE+5))
VCELL_DEBUG_PORT_VCELL_WEB=$((VCELL_DEBUG_PORT_BASE+6))
VCELL_DEPLOY_SECRETS_DIR=/usr/local/deploy
VCELL_EXPORT_BASEURL=$VCELL_EXPORT_BASEURL
VCELL_S3_EXPORT_BASEURL=$VCELL_S3_EXPORT_BASEURL
VCELL_EXPORTDIR_HOST=$VCELL_EXPORTDIR_HOST
VCELL_DATAV2_VIEWERDATA_ENABLED=${_client_datav2_viewerdata_enabled}
VCELL_DATAV2_NONSPATIAL_ENABLED=${_client_datav2_nonspatial_enabled}
VCELL_DATAV2_POSTPROCESSING_ENABLED=${_client_datav2_postprocessing_enabled}
VCELL_EVENTS_V2_ENABLED=${_client_events_v2_enabled}
VCELL_IDENTITY_V2_ENABLED=${_client_identity_v2_enabled}
VCELL_DATAV2_EXPORTS_ENABLED=${_client_datav2_exports_enabled}
VCELL_ERRORREPORTS_V2_ENABLED=${_client_errorreports_v2_enabled}
VCELL_FENICS_ENABLED=${_client_fenics_enabled}
VCELL_FIELDVIEWER_ENABLED=${_client_fieldviewer_enabled}
VCELL_TIMESERIES_V2_ENABLED=${_client_timeseries_v2_enabled}
VCELL_DICTIONARY_V2_ENABLED=${_client_dictionary_v2_enabled}
VCELL_HTC_NODELIST=$VCELL_HTC_NODELIST
VCELL_HTCLOGS_EXTERNAL=/share/apps/vcell3/htclogs
VCELL_HTCLOGS_HOST=/opt/vcelldata/htclogs
VCELL_JMS_SIM_HOST_EXTERNAL=$VCELL_JMS_SIM_HOST_EXTERNAL
VCELL_JMS_SIM_PORT_EXTERNAL=$VCELL_JMS_SIM_PORT_EXTERNAL
VCELL_JMS_SIM_RESTPORT_EXTERNAL=$VCELL_JMS_SIM_RESTPORT_EXTERNAL
VCELL_MAX_JOBS_PER_SCAN=$VCELL_MAX_JOBS_PER_SCAN
VCELL_MAX_ODE_JOBS_PER_USER=$VCELL_MAX_ODE_JOBS_PER_USER
VCELL_MAX_PDE_JOBS_PER_USER=$VCELL_MAX_PDE_JOBS_PER_USER
VCELL_MONGO_HOST_EXTERNAL=$VCELL_MONGO_HOST_EXTERNAL
VCELL_MONGO_PORT_EXTERNAL=$VCELL_MONGO_PORT_EXTERNAL
VCELL_NATIVESOLVERDIR_EXTERNAL=/share/apps/vcell3/nativesolvers
VCELL_OPT_DOCKER_IMAGE=$VCELL_OPT_DOCKER_IMAGE
VCELL_OPT_SINGULARITY_FILENAME=$VCELL_OPT_SINGULARITY_FILENAME
VCELL_OPT_SINGULARITY_IMAGE_EXTERNAL=$VCELL_OPT_SINGULARITY_IMAGE_EXTERNAL
VCELL_REPO_NAMESPACE=$VCELL_REPO_NAMESPACE
VCELL_SECRETS_DIR=/usr/local/deploy
VCELL_N5_DATADIR_HOST=/share/apps/vcell3/n5
VCELL_SIMDATADIR_ARCHIVE_EXTERNAL=/share/apps/vcell12/users
VCELL_SIMDATADIR_ARCHIVE_INTERNAL=/share/apps/vcell12/users
VCELL_SIMDATADIR_ARCHIVE_HOST=/share/apps/vcell12/users
VCELL_SIMDATADIR_EXTERNAL=/share/apps/vcell3/users
VCELL_SIMDATADIR_HOST=/opt/vcelldata/users
VCELL_SIMDATADIR_SECONDARY_EXTERNAL=/share/apps/vcell7/users
VCELL_SIMDATADIR_SECONDARY_HOST=/share/apps/vcell7/users
VCELL_SIMDATADIR_PARALLEL_EXTERNAL=/share/apps/vcell3parallel
VCELL_SITE_CAMEL=${_site_camel}
VCELL_SITE=$VCELL_SITE
VCELL_SLURM_CMD_SACCT=$VCELL_SLURM_CMD_SACCT
VCELL_SLURM_CMD_SBATCH=$VCELL_SLURM_CMD_SBATCH
VCELL_SLURM_CMD_SCANCEL=$VCELL_SLURM_CMD_SCANCEL
VCELL_SLURM_CMD_SQUEUE=$VCELL_SLURM_CMD_SQUEUE
VCELL_SLURM_LOCAL_SINGULARITY_DIR=${VCELL_SLURM_LOCAL_SINGULARITY_DIR}
VCELL_SLURM_CENTRAL_SINGULARITY_DIR=${VCELL_SLURM_CENTRAL_SINGULARITY_DIR}
VCELL_SLURM_SINGULARITY_MODULE_NAME=${VCELL_SLURM_SINGULARITY_MODULE_NAME}
VCELL_SLURM_MODULES_INIT=${VCELL_SLURM_MODULES_INIT}
VCELL_SLURM_MODULEPATH=${VCELL_SLURM_MODULEPATH}
VCELL_SLURM_PARTITION_PU=$VCELL_SLURM_PARTITION_PU
VCELL_SLURM_PARTITION=$VCELL_SLURM_PARTITION
VCELL_SLURM_QOS_PU=$VCELL_SLURM_QOS_PU
VCELL_SLURM_QOS=$VCELL_SLURM_QOS
VCELL_SLURM_RESERVATION_PU=$VCELL_SLURM_RESERVATION_PU
VCELL_SLURM_RESERVATION=$VCELL_SLURM_RESERVATION
VCELL_SLURM_TMPDIR=$VCELL_SLURM_TMPDIR
VCELL_SMTP_EMAILADDRESS=${VCELL_SMTP_EMAILADDRESS}
VCELL_SMTP_HOSTNAME=${VCELL_SMTP_HOSTNAME}
VCELL_SMTP_PORT=${VCELL_SMTP_PORT}
VCELL_SSH_CMD_RESTORE_TIMEOUT=$VCELL_SSH_CMD_RESTORE_TIMEOUT
VCELL_SSH_CMD_TIMEOUT=$VCELL_SSH_CMD_TIMEOUT
VCELL_SSL_IGNORE_CERT_PROBLEMS=false
VCELL_SSL_IGNORE_HOST_MISMATCH=true
VCELL_SUBMIT_SERVICE_HOST=submit
VCELL_TAG=$VCELL_TAG
VCELL_UPDATE_SITE=http://vcell.org/webstart/${_site_camel}
VCELL_VERSION_NUMBER=$VCELL_VERSION_NUMBER
VCELL_VERSION=${_site_camel}_Version_${VCELL_VERSION_NUMBER}_build_${VCELL_BUILD_NUMBER}
EOF

