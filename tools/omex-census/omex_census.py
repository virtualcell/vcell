#!/usr/bin/env python3
"""omex-census: how much of an OMEX corpus fits the "SED-ML -> VCML" convertible subset.

Each SED-ML output is one end-to-end path: output <- dataGenerators <- tasks <- models and
simulations. Every element along a path gets findings with a severity:

    OK      converts as-is
    TUNE    converts; only solver tuning changes (KiSAO substitution, dropped algorithm parameter)
    APPROX  converts, with a recorded loss of meaning or structure
    BLOCK   cannot be expressed in VCML

An output's severity is the worst finding on its path. An archive's verdict summarizes its outputs
(FULL, FULL_SOLVER_TUNING_ONLY, FULL_WITH_LOSS, PARTIAL, NONE, NO_SEDML, NOTHING_TO_RUN, UNREADABLE).

This is a structural census: it reads the SED-ML and model XML only. Failures that appear only when
VCell generates math or runs a solver (non-integer stochastic amounts, solver failures) are not seen.

The KiSAO ids VCell knows are read from SolverDescription.java, ErrorTolerance.java and TimeStep.java
in this checkout, so the census follows the code.

Usage:
    omex_census.py scan <out.ndjson> <COLLECTION>=<dir> [...]   # analyze every *.omex under each dir
    omex_census.py summary <out.ndjson>                          # verdict table, reasons, known-status cross-check

`scan` attaches known_status / known_failure from vcell-cli/src/main/resources/test_cases.ndjson
when the collection name and relative path match an entry there. Run with `python3 -I`.
"""
import collections
import json
import os
import posixpath
import re
import sys
import zipfile
import xml.etree.ElementTree as ET
from urllib.parse import unquote

OK, TUNE, APPROX, BLOCK = 0, 1, 2, 3
SEVERITY_NAMES = {OK: "OK", TUNE: "TUNE", APPROX: "APPROX", BLOCK: "BLOCK"}
VERDICT_ORDER = ['FULL', 'FULL_SOLVER_TUNING_ONLY', 'FULL_WITH_LOSS', 'PARTIAL', 'NONE',
                 'NO_SEDML', 'NOTHING_TO_RUN', 'UNREADABLE']
# Generic KiSAO terms ("ODE solver", root): the archive asks for any matching algorithm, not a specific one.
GENERIC_KISAO = {"0000694", "0000000"}

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
SOLVER_DIR = os.path.join(REPO_ROOT, 'vcell-core/src/main/java/cbit/vcell/solver')
TEST_CASES = os.path.join(REPO_ROOT, 'vcell-cli/src/main/resources/test_cases.ndjson')


def read_vcell_kisao_ids():
    """Returns (solver ids, algorithm-parameter ids) as 7-digit strings, read from the Java sources."""
    kisao = re.compile(r'KISAO[:_](\d{7})')
    with open(os.path.join(SOLVER_DIR, 'SolverDescription.java')) as f:
        source = f.read()
    param_block = re.search(r'enum AlgorithmParameterDescription\s*\{(.*?)\n\s*\}', source, re.S)
    param_ids = set(kisao.findall(param_block.group(1))) if param_block else set()
    for name in ('ErrorTolerance.java', 'TimeStep.java'):
        with open(os.path.join(SOLVER_DIR, name)) as f:
            param_ids |= set(kisao.findall(f.read()))
    solver_ids = set(kisao.findall(source)) - param_ids
    return solver_ids, param_ids


VCELL_SOLVER_KISAO, VCELL_PARAM_KISAO = read_vcell_kisao_ids()


def local_name(el):
    return el.tag.rsplit('}', 1)[-1]


def kisao_number(kisao_id):
    match = re.search(r'(\d{7})', kisao_id or '')
    return match.group(1) if match else (kisao_id or '')


def descendants(el, name):
    return [c for c in el.iter() if local_name(c) == name]


def first_child(el, name):
    return next((c for c in el if local_name(c) == name), None)


def normalize_entry(path):
    return posixpath.normpath(unquote(path).lstrip('./').lstrip('/'))


class Archive:
    def __init__(self, path):
        self.zip = zipfile.ZipFile(path)
        self.entries = {normalize_entry(n): n for n in self.zip.namelist()}
        self.parsed = {}

    def sedml_locations(self):
        locations = []
        manifest = self.xml('manifest.xml')
        if isinstance(manifest, ET.Element):
            for c in manifest.iter():
                if local_name(c) == 'content' and 'sed-ml' in (c.get('format') or '').lower():
                    locations.append(c.get('location'))
        return locations or [n for n in self.entries if n.lower().endswith('.sedml')]

    def xml(self, path):
        """Parsed root element, None if absent, or 'PARSE_ERROR'."""
        key = normalize_entry(path)
        if key not in self.parsed:
            entry = self.entries.get(key)
            try:
                self.parsed[key] = None if entry is None else ET.fromstring(self.zip.read(entry))
            except ET.ParseError:
                self.parsed[key] = 'PARSE_ERROR'
        return self.parsed[key]


def sbml_findings(root):
    findings = []
    for attribute, value in root.attrib.items():
        if attribute.endswith('}required') and value == 'true':
            namespace = attribute[1:].split('}')[0]
            if 'spatial' not in namespace:
                findings.append((BLOCK, 'sbml-required-package:' + namespace))
    is_spatial = any('spatial' in a for a in root.attrib)
    has_events = False
    for el in root.iter():
        if not isinstance(el.tag, str):
            continue
        name = local_name(el)
        if name == 'algebraicRule':
            findings.append((BLOCK, 'sbml-algebraic-rule'))
        elif name in ('model', 'species') and el.get('conversionFactor'):
            findings.append((BLOCK, 'sbml-conversion-factor'))
        elif name == 'csymbol' and (el.get('definitionURL') or '').endswith('/delay'):
            findings.append((BLOCK, 'sbml-delay'))
        elif name == 'compartment' and el.get('constant') == 'false':
            findings.append((BLOCK, 'sbml-nonconstant-compartment'))
        elif name == 'event':
            has_events = True
        elif name == 'reaction' and el.get('fast') == 'true':
            findings.append((APPROX, 'sbml-fast-reaction'))
    if is_spatial and has_events:
        findings.append((BLOCK, 'sbml-spatial-events'))
    return sorted(set(findings))


class SedmlDocument:
    def __init__(self, archive, location):
        self.archive = archive
        self.base_dir = posixpath.dirname(normalize_entry(location))
        root = archive.xml(location)
        if not isinstance(root, ET.Element):
            raise ValueError('sedml-unreadable')
        self.version = (root.get('level') or '?') + '.' + (root.get('version') or '?')
        self.models = {m.get('id'): m for m in descendants(root, 'model')}
        self.simulations = {s.get('id'): s for lst in descendants(root, 'listOfSimulations') for s in lst}
        self.tasks = {t.get('id'): t for lst in descendants(root, 'listOfTasks') for t in lst}
        self.data_generators = {d.get('id'): d for d in descendants(root, 'dataGenerator')}
        self.outputs = [o for lst in descendants(root, 'listOfOutputs') for o in lst]
        self.memo = {}

    def model_findings(self, model_id, visiting=()):
        key = ('model', model_id)
        if key in self.memo:
            return self.memo[key]
        model = self.models.get(model_id)
        if model is None:
            return [(BLOCK, 'missing-model-ref')]
        if model_id in visiting:
            return [(BLOCK, 'cyclic-model-ref')]
        findings = []
        source = model.get('source') or ''
        parent = source[1:] if source.startswith('#') else (source if source in self.models else None)
        if parent is not None:
            findings += self.model_findings(parent, visiting + (model_id,))
        elif source.startswith(('urn:', 'http')):
            findings.append((BLOCK, 'remote-model-source'))
        else:
            findings += self.source_file_findings(source, (model.get('language') or '').lower())
        for changes in model:
            if local_name(changes) != 'listOfChanges':
                continue
            for change in changes:
                name = local_name(change)
                if name in ('changeAttribute', 'computeChange'):
                    findings.append((OK, 'change:' + name))
                elif name in ('addXML', 'removeXML', 'changeXML'):
                    findings.append((APPROX, 'xml-change-baked:' + name))
                else:
                    findings.append((BLOCK, 'unknown-change:' + name))
        self.memo[key] = findings
        return findings

    def source_file_findings(self, source, language):
        path = source.split('#', 1)[0]
        findings = [(OK, 'source-fragment')] if '#' in source else []
        root = self.archive.xml(posixpath.join(self.base_dir, unquote(path)))
        if root is None:
            root = self.archive.xml(path)
        if root is None:
            return findings + [(BLOCK, 'model-file-missing')]
        if root == 'PARSE_ERROR':
            return findings + [(BLOCK, 'model-file-unparseable')]
        root_name = local_name(root)
        if 'cellml' in language or 'cellml' in root.tag:
            return findings + [(BLOCK, 'cellml-source')]
        if root_name == 'sbml':
            memo_key = ('sbml', id(root))
            if memo_key not in self.memo:
                self.memo[memo_key] = sbml_findings(root)
            return findings + [(OK, 'lang:sbml')] + self.memo[memo_key]
        if root_name == 'vcml':
            if 'MathModel' in {local_name(c) for c in root}:
                return findings + [(BLOCK, 'vcml-mathmodel')]
            return findings + [(OK, 'lang:vcml')]
        return findings + [(BLOCK, 'unknown-model-language:' + root_name)]

    def simulation_findings(self, simulation_id):
        simulation = self.simulations.get(simulation_id)
        if simulation is None:
            return [(BLOCK, 'missing-simulation-ref')]
        findings = []
        name = local_name(simulation)
        if name == 'uniformTimeCourse':
            initial_time = float(simulation.get('initialTime', 0))
            if initial_time != 0:
                findings.append((APPROX, 'utc-nonzero-initial-time'))
            if float(simulation.get('outputStartTime', 0)) != initial_time:
                findings.append((APPROX, 'utc-output-start-after-initial'))
        elif name == 'oneStep':
            findings.append((OK, 'sim:oneStep'))
        else:
            findings.append((BLOCK, 'sim:' + name))
        algorithm = first_child(simulation, 'algorithm')
        kisao = kisao_number(algorithm.get('kisaoID') if algorithm is not None else '')
        if kisao in GENERIC_KISAO:
            findings.append((OK, 'kisao-generic:' + kisao))
        elif kisao not in VCELL_SOLVER_KISAO:
            findings.append((TUNE, 'kisao-substitute:' + kisao))
        if algorithm is not None:
            for parameter in descendants(algorithm, 'algorithmParameter'):
                parameter_kisao = kisao_number(parameter.get('kisaoID'))
                if parameter_kisao not in VCELL_PARAM_KISAO:
                    findings.append((TUNE, 'alg-param-dropped:' + parameter_kisao))
        return findings

    def task_findings(self, task_id, visiting=()):
        key = ('task', task_id)
        if key in self.memo:
            return self.memo[key]
        task = self.tasks.get(task_id)
        if task is None:
            return [(BLOCK, 'missing-task-ref')]
        if task_id in visiting:
            return [(BLOCK, 'cyclic-task-ref')]
        name = local_name(task)
        findings = []
        if name == 'task':
            findings += self.model_findings(task.get('modelReference'))
            findings += self.simulation_findings(task.get('simulationReference'))
        elif name == 'repeatedTask':
            findings += self.repeated_task_findings(task, task_id, visiting)
        elif name == 'parameterEstimationTask':
            findings.append((BLOCK, 'task:parameterEstimation'))
        else:
            findings.append((BLOCK, 'task:' + name))
        self.memo[key] = findings
        return findings

    def repeated_task_findings(self, task, task_id, visiting):
        findings = []
        sub_tasks = descendants(task, 'subTask')
        sub_task_ids = {s.get('task') for s in sub_tasks}
        if len(sub_task_ids) > 1:
            findings.append((BLOCK, 'repeated:multiple-distinct-subtasks'))
        elif len(sub_tasks) > 1:
            findings.append((APPROX, 'repeated:duplicate-subtasks'))
        if (task.get('resetModel') or 'true').lower() == 'false':
            findings.append((BLOCK, 'repeated:resetModel-false'))
        for range_el in task.iter():
            range_name = local_name(range_el)
            if range_name == 'dataRange':
                findings.append((BLOCK, 'range:dataRange'))
            elif range_name == 'functionalRange':
                reads_model = any(local_name(v) == 'variable' for v in range_el.iter())
                findings.append((APPROX, 'range:functional-reads-model') if reads_model else (OK, 'range:functional'))
            elif range_name in ('uniformRange', 'vectorRange'):
                findings.append((OK, 'range:' + range_name))
        if not descendants(task, 'setValue'):
            # identical repeats when deterministic; trials when stochastic
            findings.append((APPROX, 'repeated:no-changes'))
        for sub_task_id in sub_task_ids:
            sub_task = self.tasks.get(sub_task_id)
            if sub_task is not None and local_name(sub_task) == 'repeatedTask':
                findings.append((OK, 'repeated:nested'))
            findings += self.task_findings(sub_task_id, visiting + (task_id,))
        return findings

    def data_generator_findings(self, data_generator_id):
        data_generator = self.data_generators.get(data_generator_id)
        if data_generator is None:
            return [(BLOCK, 'missing-datagenerator-ref')], set()
        findings, task_ids = [], set()
        for variable in descendants(data_generator, 'variable'):
            if variable.get('dimensionTerm'):
                findings.append((BLOCK, 'dg:dimension-reduction'))
            if variable.get('taskReference'):
                task_ids.add(variable.get('taskReference'))
            elif variable.get('modelReference'):
                findings.append((BLOCK, 'dg:variable-without-task'))
            symbol = variable.get('symbol')
            if symbol and 'time' not in symbol:
                findings.append((APPROX, 'dg:symbol:' + symbol.split(':')[-1]))
        if len(task_ids) > 1:
            findings.append((OK, 'dg:multi-task'))
        return findings, task_ids

    def output_findings(self, output):
        name = local_name(output)
        findings = []
        if name in ('plot3D', 'surface'):
            findings.append((APPROX, 'output:' + name + '-not-rendered'))
        elif name not in ('report', 'plot2D'):
            findings.append((BLOCK, 'output:' + name))
        references = set()
        for el in output.iter():
            for attribute in ('dataReference', 'xDataReference', 'yDataReference', 'zDataReference'):
                if el.get(attribute):
                    references.add(el.get(attribute))
            if local_name(el) == 'appliedDimension':
                findings.append((BLOCK, 'output:applied-dimension'))
        if not references:
            findings.append((APPROX, 'output:empty'))
        task_ids = set()
        for reference in references:
            data_generator_findings, referenced_tasks = self.data_generator_findings(reference)
            findings += data_generator_findings
            task_ids |= referenced_tasks
        for task_id in task_ids:
            findings += self.task_findings(task_id)
        return findings


def worst(findings):
    return max((severity for severity, _ in findings), default=OK)


def path_record(sedml, findings, **ids):
    notable = sorted({reason for severity, reason in findings if severity > OK})
    languages = {reason[5:] for _, reason in findings if reason.startswith('lang:')}
    return dict(sedml=sedml, severity=SEVERITY_NAMES[worst(findings)], findings=notable, **ids), languages


def analyze_archive(path):
    record = {'archive': path}
    try:
        archive = Archive(path)
    except (zipfile.BadZipFile, OSError) as e:
        record.update(verdict='UNREADABLE', error=str(e))
        return record
    locations = archive.sedml_locations()
    if not locations:
        record.update(verdict='NO_SEDML')
        return record
    paths, languages, versions = [], set(), set()
    for location in locations:
        try:
            document = SedmlDocument(archive, location)
        except ValueError:
            paths.append(dict(sedml=location, severity='BLOCK', findings=['sedml-unreadable']))
            continue
        versions.add(document.version)
        for output in document.outputs:
            entry, langs = path_record(location, document.output_findings(output),
                                       output=output.get('id'), type=local_name(output))
            paths.append(entry)
            languages |= langs
        if not document.outputs:
            for task_id in document.tasks:
                entry, langs = path_record(location, document.task_findings(task_id), task=task_id)
                paths.append(entry)
                languages |= langs
    severities = [p['severity'] for p in paths]
    if not severities:
        verdict = 'NOTHING_TO_RUN'
    elif all(s == 'OK' for s in severities):
        verdict = 'FULL'
    elif all(s in ('OK', 'TUNE') for s in severities):
        verdict = 'FULL_SOLVER_TUNING_ONLY'
    elif 'BLOCK' not in severities:
        verdict = 'FULL_WITH_LOSS'
    elif any(s != 'BLOCK' for s in severities):
        verdict = 'PARTIAL'
    else:
        verdict = 'NONE'
    reasons = collections.Counter(reason for p in paths for reason in p['findings'])
    record.update(verdict=verdict, languages=sorted(languages), sedml_versions=sorted(versions),
                  severity_counts=dict(collections.Counter(severities)), reasons=dict(reasons), paths=paths)
    return record


def load_known_cases():
    known = {}
    if os.path.exists(TEST_CASES):
        with open(TEST_CASES) as f:
            for line in f:
                case = json.loads(line)
                known[(case['test_collection'], case['file_path'])] = case
    return known


def scan(out_path, collection_specs):
    known = load_known_cases()
    count = 0
    with open(out_path, 'w') as out:
        for spec in collection_specs:
            collection, root = spec.split('=', 1)
            for directory, _, file_names in sorted(os.walk(root)):
                for file_name in sorted(file_names):
                    if not file_name.endswith('.omex'):
                        continue
                    full_path = os.path.join(directory, file_name)
                    relative = os.path.relpath(full_path, root)
                    record = analyze_archive(full_path)
                    case = (known.get((collection, relative))
                            or known.get((collection, re.sub(r'(\.spec)?\.omex$', '', relative))) or {})
                    record.update(collection=collection, relative_path=relative,
                                  known_status=case.get('known_status'), known_failure=case.get('known_failure_type'))
                    out.write(json.dumps(record) + '\n')
                    count += 1
    print(f'{count} archives -> {out_path}')


def summary(out_path):
    with open(out_path) as f:
        records = [json.loads(line) for line in f]
    collections_seen = sorted({r['collection'] for r in records})
    verdicts = collections.Counter((r['collection'], r['verdict']) for r in records)
    used = [v for v in VERDICT_ORDER if any(verdicts[(c, v)] for c in collections_seen)]
    print('collection', *used, sep='\t')
    for collection in collections_seen:
        print(collection, *[verdicts[(collection, v)] for v in used], sep='\t')
    print('TOTAL', *[sum(verdicts[(c, v)] for c in collections_seen) for v in used], sep='\t')

    def counted(prefixes_excluded=()):
        counter = collections.Counter()
        for r in records:
            counter.update({re.sub(r':\d{7}$', '', k) if k.startswith(prefixes_excluded) else k
                            for k in r.get('reasons', {})})
        return counter
    print('\nArchives affected, by reason (KiSAO ids collapsed):')
    for reason, n in counted(('kisao-', 'alg-param-')).most_common():
        print(f'  {n:5d}  {reason}')
    print('\nModel languages:', dict(collections.Counter(tuple(r.get('languages', [])) for r in records)))
    print('\nCensus verdict vs known CLI status (archives with a known status):')
    cross = collections.Counter((r['verdict'], r['known_status'], r['known_failure'])
                                for r in records if r.get('known_status'))
    for (verdict, status, failure), n in sorted(cross.items(), key=lambda t: (VERDICT_ORDER.index(t[0][0]), str(t[0][1:]))):
        print(f'  {n:5d}  {verdict:24s} {status:5s} {failure or ""}')


def main(argv):
    if len(argv) >= 3 and argv[1] == 'scan':
        scan(argv[2], argv[3:])
    elif len(argv) == 3 and argv[1] == 'summary':
        summary(argv[2])
    else:
        print(__doc__)
        return 2
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
