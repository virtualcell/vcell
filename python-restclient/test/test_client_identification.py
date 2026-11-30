# coding: utf-8

"""
python-restclient identifies itself on every request (docs/api-style-guide.md section 6.3).

Not generated: listed in .openapi-generator-ignore. The hook into ApiClient is
added by tools/python-fix.sh after each regeneration.
"""

import unittest
from unittest import mock

import urllib3

import vcell_client
from vcell_client.api.publication_resource_api import PublicationResourceApi
from vcell_client.api_client import ApiClient
from vcell_client.client_identification import client_version
from vcell_client.configuration import Configuration


class TestClientIdentification(unittest.TestCase):

    def _sent_headers(self, api_client: ApiClient) -> dict:
        """Makes one real API call down to urllib3 and returns the headers it sent."""
        response = urllib3.HTTPResponse(
            body=b"[]", status=200, headers={"Content-Type": "application/json"}, preload_content=True
        )
        with mock.patch.object(api_client.rest_client.pool_manager, "request", return_value=response) as request:
            PublicationResourceApi(api_client).get_publications()
        self.assertEqual(1, request.call_count)
        return request.call_args.kwargs["headers"]

    def test_every_request_sends_both_headers(self) -> None:
        headers = self._sent_headers(ApiClient(Configuration(host="http://localhost:9000")))
        self.assertEqual("python-restclient", headers.get("VCell-Client"))
        self.assertEqual(client_version(), headers.get("VCell-Client-Version"))

    def test_the_default_client_identifies_itself_too(self) -> None:
        headers = self._sent_headers(ApiClient())
        self.assertEqual("python-restclient", headers.get("VCell-Client"))
        self.assertTrue(headers.get("VCell-Client-Version"))

    def test_the_version_is_the_package_version(self) -> None:
        self.assertEqual(vcell_client.__version__, client_version())

    def test_a_wrapping_client_can_override_the_headers(self) -> None:
        api_client = ApiClient(Configuration(host="http://localhost:9000"))
        api_client.set_default_header("VCell-Client", "pyvcell")
        api_client.set_default_header("VCell-Client-Version", "0.1.10")
        headers = self._sent_headers(api_client)
        self.assertEqual("pyvcell", headers.get("VCell-Client"))
        self.assertEqual("0.1.10", headers.get("VCell-Client-Version"))

    def test_a_header_passed_to_the_constructor_is_kept(self) -> None:
        configuration = Configuration(host="http://localhost:9000")
        headers = self._sent_headers(ApiClient(configuration, header_name="VCell-Client", header_value="my-script"))
        self.assertEqual("my-script", headers.get("VCell-Client"))
        self.assertEqual(client_version(), headers.get("VCell-Client-Version"))

        headers = self._sent_headers(ApiClient(configuration, header_name="vcell-client-version", header_value="2.0"))
        self.assertEqual("2.0", headers.get("vcell-client-version"))
        self.assertNotIn("VCell-Client-Version", headers, "no second, differently-cased copy")
        self.assertEqual("python-restclient", headers.get("VCell-Client"))


if __name__ == "__main__":
    unittest.main()
