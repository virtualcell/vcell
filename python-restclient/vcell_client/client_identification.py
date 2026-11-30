# coding: utf-8

"""
Client identification for the VCell API (docs/api-style-guide.md section 6.3).

Every ApiClient sends ``VCell-Client: python-restclient`` and
``VCell-Client-Version: <package version>``, so the server can count requests
per client and client version.

This module is NOT generated. ``tools/python-fix.sh`` makes the generated
``ApiClient.__init__`` call :func:`identify` after every regeneration, and the
module is listed in ``.openapi-generator-ignore``.
"""

CLIENT_HEADER = "VCell-Client"
VERSION_HEADER = "VCell-Client-Version"
CLIENT_NAME = "python-restclient"
DISTRIBUTION_NAME = "vcell_client"


def client_version() -> str:
    """The installed package version, or the generated ``__version__`` when not installed."""
    try:
        from importlib.metadata import PackageNotFoundError, version

        try:
            return version(DISTRIBUTION_NAME)
        except PackageNotFoundError:
            pass
    except ImportError:
        pass
    import vcell_client

    return getattr(vcell_client, "__version__", "unknown")


def identification_headers() -> dict:
    """The two identification headers, as a dict."""
    return {CLIENT_HEADER: CLIENT_NAME, VERSION_HEADER: client_version()}


def identify(api_client) -> None:
    """Adds the identification headers to an ApiClient's default headers.

    A header the caller already set (``ApiClient(header_name=..., header_value=...)``)
    is kept; header names are compared without regard to case. A caller that wraps
    this client (pyvcell, say) may also set its own values afterwards with
    ``api_client.set_default_header``.
    """
    present = {name.lower() for name in api_client.default_headers}
    for name, value in identification_headers().items():
        if name.lower() not in present:
            api_client.set_default_header(name, value)
