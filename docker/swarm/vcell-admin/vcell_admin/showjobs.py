"""showjobs: all users' simulation jobs from GET /api/v2/admin/simulation-jobs (listSimulationJobs).

Authentication: a bearer access token for a VCell administrator, read from VCELL_API_TOKEN (the
same variable LiveVCInfoContainerRoundTripTest uses). The server decides who is an administrator
from VCell's database, not from the token.
"""
import json
from typing import Callable, Dict, List, Optional

from tabulate import tabulate

PATH = "/api/v2/admin/simulation-jobs"
MAX_PAGE = 500  # the endpoint's largest page
STATES = {"w": "waiting", "q": "queued", "d": "dispatched", "r": "running",
          "c": "completed", "s": "stopped", "f": "failed"}


class JobQueryError(Exception):
    pass


def query_params(status: str, user_id: Optional[str] = None, sim_id: Optional[str] = None,
                 task_id: Optional[str] = None, site: Optional[str] = None,
                 compute_host: Optional[str] = None, has_data: Optional[bool] = None,
                 submitted_from: Optional[str] = None, submitted_to: Optional[str] = None) -> Dict:
    """The endpoint's filters from the command's options; options left unset are left out."""
    unknown = set(status) - set(STATES) - {"a"}
    if unknown:
        raise JobQueryError(f"unknown status letter(s) {''.join(sorted(unknown))}: use a, w, q, d, r, c, s, f")
    params = {
        "state": None if "a" in status else [STATES[c] for c in STATES if c in status],
        "userId": user_id, "simulationId": sim_id, "taskId": task_id, "site": site,
        "computeHost": compute_host, "submittedFrom": submitted_from, "submittedTo": submitted_to,
        "hasData": None if has_data is None else str(has_data).lower(),  # requests would send "True"
    }
    return {k: v for k, v in params.items() if v is not None}


def describe_problem(response) -> str:
    """A one-line explanation of an error response (RFC 9457 problem details when the server sent them)."""
    try:
        problem = response.json()
    except ValueError:
        problem = {}
    slug = str(problem.get("type", "")).rsplit("/", 1)[-1]
    detail = problem.get("detail") or response.reason or ""
    if response.status_code == 401:
        return f"not authenticated (401): the server refused VCELL_API_TOKEN. {detail}".strip()
    if response.status_code == 403:
        return f"not allowed (403, {slug or 'forbidden'}): an administrator's token is required. {detail}".strip()
    errors = problem.get("errors") or []
    if any(e.get("code") == "invalid-cursor" for e in errors):
        return "the server refused the paging cursor (invalid-cursor); run the query again from the start"
    if slug == "validation-failed":
        fields = "; ".join(f"{e.get('field')}: {e.get('code')} ({e.get('message', '')})" for e in errors)
        return f"invalid query (400 validation-failed): {fields or detail}"
    return f"request failed ({response.status_code} {slug}): {detail}".strip()


def fetch_jobs(http_get: Callable, base_url: str, token: str, params: Dict, limit: int) -> List[Dict]:
    """Reads pages, following nextCursor until it is null or `limit` jobs are read.
    A page may be empty while nextCursor is not null; paging goes on."""
    items: List[Dict] = []
    cursor = None
    while len(items) < limit:
        page_params = dict(params, limit=min(MAX_PAGE, limit - len(items)))
        if cursor is not None:
            page_params["cursor"] = cursor
        response = http_get(base_url.rstrip("/") + PATH, params=page_params, timeout=60,
                            headers={"Authorization": f"Bearer {token}", "Accept": "application/json"})
        if response.status_code != 200:
            raise JobQueryError(describe_problem(response))
        page = response.json()
        items.extend(page["items"])
        cursor = page.get("nextCursor")
        if cursor is None:
            break
    return items[:limit]


COLUMNS = ["submittedAt", "ownerName", "simulationId", "runId", "jobIndex", "taskId", "state",
           "hasData", "site", "solver", "document", "message"]


def document_label(doc: Optional[Dict]) -> str:
    if not doc:
        return ""
    if doc.get("bioModelId"):
        return f"BioModel {doc.get('bioModelName', '')} ({doc['bioModelId']}) / {doc.get('applicationName', '')}"
    return f"MathModel {doc.get('mathModelName', '')} ({doc.get('mathModelId', '')})"


def format_jobs(items: List[Dict], as_json: bool) -> str:
    if as_json:
        return json.dumps(items, indent=2)
    rows = [[document_label(job.get("document")) if col == "document" else job.get(col, "") for col in COLUMNS]
            for job in items]
    return tabulate(rows, headers=COLUMNS) + f"\n{len(items)} job(s)"
