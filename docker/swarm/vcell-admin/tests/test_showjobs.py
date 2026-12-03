import json

import pytest
from typer.testing import CliRunner

from vcell_admin import cli, showjobs


class FakeResponse:
    def __init__(self, status_code, body=None, reason=""):
        self.status_code, self._body, self.reason = status_code, body, reason

    def json(self):
        if self._body is None:
            raise ValueError("no JSON")
        return self._body


class FakeGet:
    """Stands in for requests.get: answers the given responses in order and records each call."""

    def __init__(self, *responses):
        self.responses, self.calls = list(responses), []

    def __call__(self, url, params=None, headers=None, timeout=None):
        self.calls.append({"url": url, "params": dict(params), "headers": headers})
        return self.responses.pop(0)


def job(sim_id, **extra):
    return dict({"simulationId": sim_id, "runId": "1", "jobIndex": 0, "taskId": "16", "state": "running",
                 "hasData": False}, **extra)


def page(items, next_cursor=None):
    return FakeResponse(200, {"items": items, "nextCursor": next_cursor})


# --- option-to-query mapping ---

def test_default_status_is_the_active_states():
    assert showjobs.query_params("wqdr") == {"state": ["waiting", "queued", "dispatched", "running"]}


def test_all_states_sends_no_state_filter():
    assert showjobs.query_params("a") == {}


def test_unknown_status_letter_is_refused():
    with pytest.raises(showjobs.JobQueryError, match="unknown status letter"):
        showjobs.query_params("rx")


def test_cli_options_map_to_the_endpoint_parameters(monkeypatch):
    fake = FakeGet(page([]))
    monkeypatch.setattr(cli, "get", fake)
    monkeypatch.setenv("VCELL_API_TOKEN", "tok")
    result = CliRunner().invoke(cli.app, [
        "showjobs", "--userId", "42", "--simId", "301", "--taskId", "48", "--site", "REL",
        "--computeHost", "node7", "--noData", "--from", "2026-11-01T00:00:00Z", "--to", "2026-11-02T00:00:00-05:00",
        "--status", "cfs", "--limit", "20", "--base-url", "https://example.org/"])
    assert result.exit_code == 0, result.output
    assert fake.calls == [{
        "url": "https://example.org/api/v2/admin/simulation-jobs",
        "params": {"state": ["completed", "stopped", "failed"], "userId": "42", "simulationId": "301",
                   "taskId": "48", "site": "REL", "computeHost": "node7", "hasData": "false",
                   "submittedFrom": "2026-11-01T00:00:00Z", "submittedTo": "2026-11-02T00:00:00-05:00",
                   "limit": 20},
        "headers": {"Authorization": "Bearer tok", "Accept": "application/json"}}]


def test_has_data_true_is_sent_lower_case():
    assert showjobs.query_params("a", has_data=True) == {"hasData": "true"}


# --- paging ---

def test_follows_next_cursor_across_pages_including_an_empty_one():
    fake = FakeGet(page([job("1"), job("2")], "c1"), page([], "c2"), page([job("3")], None))
    items = showjobs.fetch_jobs(fake, "https://h", "tok", {"site": "REL"}, 500)
    assert [j["simulationId"] for j in items] == ["1", "2", "3"]
    assert [c["params"].get("cursor") for c in fake.calls] == [None, "c1", "c2"]
    assert all(c["params"]["site"] == "REL" for c in fake.calls)  # the same filters on every page


def test_stops_at_limit_and_asks_only_for_what_is_left():
    fake = FakeGet(page([job("1"), job("2")], "c1"), page([job("3")], "c2"))
    items = showjobs.fetch_jobs(fake, "https://h", "tok", {}, 3)
    assert [j["simulationId"] for j in items] == ["1", "2", "3"]
    assert [c["params"]["limit"] for c in fake.calls] == [3, 1]


def test_page_size_never_exceeds_the_endpoint_maximum():
    fake = FakeGet(page([], None))
    showjobs.fetch_jobs(fake, "https://h", "tok", {}, 2000)
    assert fake.calls[0]["params"]["limit"] == 500


# --- errors ---

@pytest.mark.parametrize("response, expected", [
    (FakeResponse(401, {"type": "/api/problems/not-authenticated", "status": 401}), "not authenticated (401)"),
    (FakeResponse(403, {"type": "/api/problems/account-not-linked", "status": 403}), "403, account-not-linked"),
    (FakeResponse(403, {"type": "/api/problems/forbidden", "status": 403}), "403, forbidden"),
    (FakeResponse(400, {"type": "/api/problems/validation-failed", "status": 400, "errors": [
        {"field": "submittedFrom", "code": "invalid-value", "message": "needs an offset"}]}),
     "invalid query (400 validation-failed): submittedFrom: invalid-value (needs an offset)"),
    (FakeResponse(400, {"type": "/api/problems/validation-failed", "status": 400, "errors": [
        {"field": "cursor", "code": "invalid-cursor"}]}), "refused the paging cursor (invalid-cursor)"),
    (FakeResponse(502, None, "Bad Gateway"), "request failed (502 ): Bad Gateway"),
])
def test_error_responses_are_explained(response, expected):
    with pytest.raises(showjobs.JobQueryError) as e:
        showjobs.fetch_jobs(FakeGet(response), "https://h", "tok", {}, 10)
    assert expected in str(e.value)


def test_cli_reports_an_error_and_exits_1(monkeypatch):
    monkeypatch.setattr(cli, "get", FakeGet(page([job("1")], "c1"), FakeResponse(400, {
        "type": "/api/problems/validation-failed", "errors": [{"field": "cursor", "code": "invalid-cursor"}]})))
    monkeypatch.setenv("VCELL_API_TOKEN", "tok")
    result = CliRunner(mix_stderr=False).invoke(cli.app, ["showjobs"])
    assert result.exit_code == 1
    assert "invalid-cursor" in result.stderr and result.stdout == ""


def test_cli_without_a_token_exits_2_without_calling_the_server(monkeypatch):
    fake = FakeGet()
    monkeypatch.setattr(cli, "get", fake)
    monkeypatch.delenv("VCELL_API_TOKEN", raising=False)
    result = CliRunner(mix_stderr=False).invoke(cli.app, ["showjobs"])
    assert result.exit_code == 2 and "VCELL_API_TOKEN" in result.stderr and fake.calls == []


# --- output ---

ITEMS = [job("301", ownerName="alice", site="REL", submittedAt="2026-11-30T10:00:00-05:00",
             document={"bioModelId": "7", "bioModelName": "Ran", "applicationName": "app1"}),
         job("302", ownerName="bob", state="completed", hasData=True,
             document={"mathModelId": "9", "mathModelName": "M"}),
         job("303")]


def test_table_has_one_row_per_job_with_document_labels():
    lines = showjobs.format_jobs(ITEMS, as_json=False).splitlines()
    assert lines[0].split() == showjobs.COLUMNS
    assert "alice" in lines[2] and "BioModel Ran (7) / app1" in lines[2]
    assert "bob" in lines[3] and "MathModel M (9)" in lines[3] and "completed" in lines[3]
    assert lines[-1] == "3 job(s)"


def test_json_output_is_the_items_unchanged():
    assert json.loads(showjobs.format_jobs(ITEMS, as_json=True)) == ITEMS
