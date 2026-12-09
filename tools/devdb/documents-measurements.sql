-- API v2 documents design (docs/api-v2-documents-design.md), build step 1: read-only measurements on the shared
-- Oracle database. Run with tools/devdb/run-documents-measurements.sh (prompts for the vcell_dev password; one login
-- attempt; a read-only connection and transaction, rolled back at the end). Never run it as the schema owner.
--
-- Format, which DocumentsMeasurementsTest parses and checks: each statement follows a line "-- measurement: <name>"
-- and ends with ";" at the end of a line. Every statement is a single SELECT (or WITH ... SELECT); the test refuses
-- anything else before it connects. Tables are qualified with VCELL; the runner substitutes VCELL_DEVDB_SCHEMA when
-- it is set. dbms_lob.getlength counts characters for a CLOB (the cached VCML; ASCII, so close to bytes) and bytes
-- for a BLOB (image data).
--
-- The output names no user: owners appear as their numeric key only.

-- measurement: version-tables
-- Rows, branches, public rows and public branches, rows with a branch point (versionPRef), and the longest branch.
SELECT 'vc_biomodel' AS tbl, a.versions, a.branches, a.public_versions, a.public_branches, a.with_branch_point, l.longest_branch
  FROM (SELECT COUNT(*) AS versions, COUNT(DISTINCT versionBranchID) AS branches,
               SUM(CASE WHEN privacy = 0 THEN 1 ELSE 0 END) AS public_versions,
               COUNT(DISTINCT CASE WHEN privacy = 0 THEN versionBranchID END) AS public_branches,
               COUNT(versionPRef) AS with_branch_point FROM VCELL.vc_biomodel) a
 CROSS JOIN (SELECT MAX(COUNT(*)) AS longest_branch FROM VCELL.vc_biomodel GROUP BY versionBranchID) l
UNION ALL
SELECT 'vc_mathmodel' AS tbl, a.versions, a.branches, a.public_versions, a.public_branches, a.with_branch_point, l.longest_branch
  FROM (SELECT COUNT(*) AS versions, COUNT(DISTINCT versionBranchID) AS branches,
               SUM(CASE WHEN privacy = 0 THEN 1 ELSE 0 END) AS public_versions,
               COUNT(DISTINCT CASE WHEN privacy = 0 THEN versionBranchID END) AS public_branches,
               COUNT(versionPRef) AS with_branch_point FROM VCELL.vc_mathmodel) a
 CROSS JOIN (SELECT MAX(COUNT(*)) AS longest_branch FROM VCELL.vc_mathmodel GROUP BY versionBranchID) l
UNION ALL
SELECT 'vc_geometry' AS tbl, a.versions, a.branches, a.public_versions, a.public_branches, a.with_branch_point, l.longest_branch
  FROM (SELECT COUNT(*) AS versions, COUNT(DISTINCT versionBranchID) AS branches,
               SUM(CASE WHEN privacy = 0 THEN 1 ELSE 0 END) AS public_versions,
               COUNT(DISTINCT CASE WHEN privacy = 0 THEN versionBranchID END) AS public_branches,
               COUNT(versionPRef) AS with_branch_point FROM VCELL.vc_geometry) a
 CROSS JOIN (SELECT MAX(COUNT(*)) AS longest_branch FROM VCELL.vc_geometry GROUP BY versionBranchID) l
UNION ALL
SELECT 'vc_image' AS tbl, a.versions, a.branches, a.public_versions, a.public_branches, a.with_branch_point, l.longest_branch
  FROM (SELECT COUNT(*) AS versions, COUNT(DISTINCT versionBranchID) AS branches,
               SUM(CASE WHEN privacy = 0 THEN 1 ELSE 0 END) AS public_versions,
               COUNT(DISTINCT CASE WHEN privacy = 0 THEN versionBranchID END) AS public_branches,
               COUNT(versionPRef) AS with_branch_point FROM VCELL.vc_image) a
 CROSS JOIN (SELECT MAX(COUNT(*)) AS longest_branch FROM VCELL.vc_image GROUP BY versionBranchID) l;

-- measurement: version-flags
-- Versions by versionFlag (0 Current, 1 Archived, 3 Published) and privacy class (public, private, a group).
SELECT tbl, versionFlag, access_class, COUNT(*) AS versions FROM (
  SELECT 'vc_biomodel' AS tbl, versionFlag, CASE WHEN privacy = 0 THEN 'public' WHEN privacy = 1 THEN 'private' ELSE 'group' END AS access_class FROM VCELL.vc_biomodel
  UNION ALL SELECT 'vc_mathmodel', versionFlag, CASE WHEN privacy = 0 THEN 'public' WHEN privacy = 1 THEN 'private' ELSE 'group' END FROM VCELL.vc_mathmodel
  UNION ALL SELECT 'vc_geometry', versionFlag, CASE WHEN privacy = 0 THEN 'public' WHEN privacy = 1 THEN 'private' ELSE 'group' END FROM VCELL.vc_geometry
  UNION ALL SELECT 'vc_image', versionFlag, CASE WHEN privacy = 0 THEN 'public' WHEN privacy = 1 THEN 'private' ELSE 'group' END FROM VCELL.vc_image
) GROUP BY tbl, versionFlag, access_class ORDER BY tbl, versionFlag, access_class;

-- measurement: branch-order
-- Design §4.3: along a branch in key order, how often a later key has an earlier date (inversions) or the same
-- date; and how many branches hold more than one owner or more than one name.
SELECT tbl, COUNT(prev_date) AS pairs,
       SUM(CASE WHEN versionDate < prev_date THEN 1 ELSE 0 END) AS date_inversions,
       SUM(CASE WHEN versionDate = prev_date THEN 1 ELSE 0 END) AS equal_dates,
       SUM(CASE WHEN ownerRef <> prev_owner THEN 1 ELSE 0 END) AS owner_changes,
       SUM(CASE WHEN name <> prev_name THEN 1 ELSE 0 END) AS name_changes
  FROM (
  SELECT 'vc_biomodel' AS tbl, versionDate, ownerRef, name,
         LAG(versionDate) OVER (PARTITION BY versionBranchID ORDER BY id) AS prev_date,
         LAG(ownerRef) OVER (PARTITION BY versionBranchID ORDER BY id) AS prev_owner,
         LAG(name) OVER (PARTITION BY versionBranchID ORDER BY id) AS prev_name FROM VCELL.vc_biomodel
  UNION ALL
  SELECT 'vc_mathmodel', versionDate, ownerRef, name, LAG(versionDate) OVER (PARTITION BY versionBranchID ORDER BY id),
         LAG(ownerRef) OVER (PARTITION BY versionBranchID ORDER BY id), LAG(name) OVER (PARTITION BY versionBranchID ORDER BY id) FROM VCELL.vc_mathmodel
  UNION ALL
  SELECT 'vc_geometry', versionDate, ownerRef, name, LAG(versionDate) OVER (PARTITION BY versionBranchID ORDER BY id),
         LAG(ownerRef) OVER (PARTITION BY versionBranchID ORDER BY id), LAG(name) OVER (PARTITION BY versionBranchID ORDER BY id) FROM VCELL.vc_geometry
  UNION ALL
  SELECT 'vc_image', versionDate, ownerRef, name, LAG(versionDate) OVER (PARTITION BY versionBranchID ORDER BY id),
         LAG(ownerRef) OVER (PARTITION BY versionBranchID ORDER BY id), LAG(name) OVER (PARTITION BY versionBranchID ORDER BY id) FROM VCELL.vc_image
) GROUP BY tbl ORDER BY tbl;

-- measurement: vcml-size
-- Design §4.6: the stored (cached) VCML per type. Geometries and images have no cached VCML; see image-size.
SELECT 'vc_biomodelxml' AS tbl, COUNT(*) AS documents, MAX(len) AS max_chars, ROUND(AVG(len)) AS mean_chars,
       PERCENTILE_DISC(0.5) WITHIN GROUP (ORDER BY len) AS p50_chars,
       PERCENTILE_DISC(0.99) WITHIN GROUP (ORDER BY len) AS p99_chars,
       SUM(CASE WHEN len > 20000000 THEN 1 ELSE 0 END) AS over_20mb,
       SUM(CASE WHEN len > 10000000 THEN 1 ELSE 0 END) AS over_10mb
  FROM (SELECT dbms_lob.getlength(bmxml) AS len FROM VCELL.vc_biomodelxml)
UNION ALL
SELECT 'vc_mathmodelxml', COUNT(*), MAX(len), ROUND(AVG(len)), PERCENTILE_DISC(0.5) WITHIN GROUP (ORDER BY len),
       PERCENTILE_DISC(0.99) WITHIN GROUP (ORDER BY len), SUM(CASE WHEN len > 20000000 THEN 1 ELSE 0 END),
       SUM(CASE WHEN len > 10000000 THEN 1 ELSE 0 END)
  FROM (SELECT dbms_lob.getlength(mmxml) AS len FROM VCELL.vc_mathmodelxml);

-- measurement: vcml-largest
-- The ten largest cached BioModel and MathModel VCML documents: key, access and flag, length.
SELECT * FROM (
  SELECT 'biomodel' AS kind, b.id, b.privacy, b.versionFlag, dbms_lob.getlength(x.bmxml) AS chars
    FROM VCELL.vc_biomodelxml x JOIN VCELL.vc_biomodel b ON b.id = x.biomodelRef
  UNION ALL
  SELECT 'mathmodel', m.id, m.privacy, m.versionFlag, dbms_lob.getlength(x.mmxml)
    FROM VCELL.vc_mathmodelxml x JOIN VCELL.vc_mathmodel m ON m.id = x.mathmodelRef
  ORDER BY chars DESC
) WHERE ROWNUM <= 10;

-- measurement: image-size
-- Design §4.6: images by voxel count and by stored (compressed) pixel bytes, which a geometry save carries.
SELECT COUNT(*) AS images, MAX(i.numX * i.numY * i.numZ) AS max_voxels,
       PERCENTILE_DISC(0.99) WITHIN GROUP (ORDER BY i.numX * i.numY * i.numZ) AS p99_voxels,
       MAX(dbms_lob.getlength(d.data)) AS max_data_bytes,
       PERCENTILE_DISC(0.99) WITHIN GROUP (ORDER BY dbms_lob.getlength(d.data)) AS p99_data_bytes,
       SUM(dbms_lob.getlength(d.data)) AS total_data_bytes
  FROM VCELL.vc_image i JOIN VCELL.vc_imagedata d ON d.imageRef = i.id;

-- measurement: image-largest
SELECT * FROM (
  SELECT i.id, i.privacy, i.numX, i.numY, i.numZ, i.numX * i.numY * i.numZ AS voxels, dbms_lob.getlength(d.data) AS data_bytes
    FROM VCELL.vc_image i JOIN VCELL.vc_imagedata d ON d.imageRef = i.id
   ORDER BY voxels DESC
) WHERE ROWNUM <= 5;

-- measurement: public-vcml-bytes
-- Design §3.3: what a client downloading every public BioModel and MathModel VCML would read.
SELECT 'biomodel' AS kind, COUNT(*) AS public_versions, SUM(dbms_lob.getlength(x.bmxml)) AS vcml_chars
  FROM VCELL.vc_biomodel b JOIN VCELL.vc_biomodelxml x ON x.biomodelRef = b.id WHERE b.privacy = 0
UNION ALL
SELECT 'mathmodel', COUNT(*), SUM(dbms_lob.getlength(x.mmxml))
  FROM VCELL.vc_mathmodel m JOIN VCELL.vc_mathmodelxml x ON x.mathmodelRef = m.id WHERE m.privacy = 0;

-- measurement: heavy-owners
-- Design §3.3, Q-8: the ten owners with the most versions over the four types (their own list), and how many of
-- those are public. A signed-in list with every scope is about own + shared + every public version.
SELECT * FROM (
  SELECT ownerRef, SUM(bm) AS biomodels, SUM(mm) AS mathmodels, SUM(g) AS geometries, SUM(im) AS images,
         SUM(bm + mm + g + im) AS total, SUM(pub) AS public_versions
    FROM (
      SELECT ownerRef, 1 AS bm, 0 AS mm, 0 AS g, 0 AS im, CASE WHEN privacy = 0 THEN 1 ELSE 0 END AS pub FROM VCELL.vc_biomodel
      UNION ALL SELECT ownerRef, 0, 1, 0, 0, CASE WHEN privacy = 0 THEN 1 ELSE 0 END FROM VCELL.vc_mathmodel
      UNION ALL SELECT ownerRef, 0, 0, 1, 0, CASE WHEN privacy = 0 THEN 1 ELSE 0 END FROM VCELL.vc_geometry
      UNION ALL SELECT ownerRef, 0, 0, 0, 1, CASE WHEN privacy = 0 THEN 1 ELSE 0 END FROM VCELL.vc_image
    ) GROUP BY ownerRef ORDER BY total DESC
) WHERE ROWNUM <= 10;

-- measurement: indexes
-- Design §4.3, §5.6: the indexes prod has on the four version tables, their cached-VCML tables and the publication
-- links (ALL_IND_COLUMNS shows the indexes of tables this account can read).
SELECT c.table_name, c.index_name, i.uniqueness, c.column_position, c.column_name
  FROM all_ind_columns c JOIN all_indexes i ON i.owner = c.index_owner AND i.index_name = c.index_name
 WHERE c.table_owner = 'VCELL'
   AND c.table_name IN ('VC_BIOMODEL', 'VC_MATHMODEL', 'VC_GEOMETRY', 'VC_IMAGE', 'VC_BIOMODELXML', 'VC_MATHMODELXML',
                        'VC_PUBLICATIONMODELLINK')
 ORDER BY c.table_name, c.index_name, c.column_position;

-- measurement: publication-links
-- Design §5.2, Q-7: publication links by the linked version's flag (a link to a non-published version is one that
-- today's delete can remove with its version).
SELECT 'biomodel' AS kind, b.versionFlag, COUNT(*) AS links
  FROM VCELL.vc_publicationmodellink l JOIN VCELL.vc_biomodel b ON b.id = l.biomodelRef GROUP BY b.versionFlag
UNION ALL
SELECT 'mathmodel', m.versionFlag, COUNT(*)
  FROM VCELL.vc_publicationmodellink l JOIN VCELL.vc_mathmodel m ON m.id = l.mathmodelRef GROUP BY m.versionFlag
ORDER BY 1, 2;
