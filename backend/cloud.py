"""Verifies the Firebase ID tokens that the cloud tier of DiscLab's throw API requires.

A token is a JWT signed by Firebase Auth with one of Google's rotating keys. It is accepted when its
signature, expiry and issue time hold, its audience is the Firebase project, its issuer is
https://securetoken.google.com/<project>, and it names a user. The PC's tier never loads this module.
"""

from __future__ import annotations

import http.client
import json
import re
import threading
import time
import urllib.request
from collections.abc import Callable, Mapping

from google.auth import exceptions, jwt

# The public certificates that sign Firebase ID tokens, keyed by key ID.
CERTS_URL = "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com"
# The time in s that fetched certificates are kept when the answer names no max-age.
DEFAULT_CERTS_MAX_AGE_S = 3600.0
# The clock difference in s between Google and this server that a token's times may show.
CLOCK_SKEW_S = 10
# The time in s that a fetch of the certificates may take.
FETCH_TIMEOUT_S = 10.0


class InvalidToken(Exception):
    """A token that is missing, malformed, expired or issued for another project."""


class CertificatesUnavailable(OSError):
    """Google's certificates for Firebase ID tokens can't be fetched or read at the moment."""


def fetch_certs() -> tuple[dict[str, str], float]:
    """Returns Google's certificates for Firebase ID tokens and the time in s they may be kept."""
    with urllib.request.urlopen(CERTS_URL, timeout=FETCH_TIMEOUT_S) as response:
        certs = json.loads(response.read())
        cache_control = response.headers.get("Cache-Control", "")
    match = re.search(r"max-age=(\d+)", cache_control)
    return certs, float(match.group(1)) if match else DEFAULT_CERTS_MAX_AGE_S


class FirebaseVerifier:
    """Verifies Firebase ID tokens for one project and returns the user ID each one names.

    The certificates are fetched with fetch and kept for as long as their answer allows, measured on
    clock in s.
    """

    def __init__(
        self,
        project_id: str,
        fetch: Callable[[], tuple[Mapping[str, str], float]] = fetch_certs,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        if not project_id:
            raise ValueError("the Firebase project ID is empty")
        self.project_id = project_id
        self.issuer = f"https://securetoken.google.com/{project_id}"
        self._fetch = fetch
        self._clock = clock
        self._lock = threading.Lock()
        self._certs: Mapping[str, str] = {}
        self._expires_at = float("-inf")

    def _current_certs(self) -> Mapping[str, str]:
        """Returns the kept certificates, fetched again once they have expired.

        Raises CertificatesUnavailable when they can't be fetched or read.
        """
        with self._lock:
            if self._clock() >= self._expires_at:
                try:
                    certs, max_age_s = self._fetch()
                    certs = dict(certs)
                    max_age_s = float(max_age_s)
                except (OSError, ValueError, TypeError, http.client.HTTPException) as error:
                    raise CertificatesUnavailable(f"the signing certificates can't be fetched: {error}") from error
                self._certs = certs
                self._expires_at = self._clock() + max_age_s
            return self._certs

    def __call__(self, token: str) -> str:
        """Returns the user ID of a valid token.

        Raises InvalidToken for any other token, and CertificatesUnavailable when the certificates
        can't be fetched or read.
        """
        certs = self._current_certs()
        try:
            claims = jwt.decode(token, certs=certs, audience=self.project_id, clock_skew_in_seconds=CLOCK_SKEW_S)
        except (ValueError, exceptions.GoogleAuthError) as error:
            raise InvalidToken(str(error)) from error
        if claims.get("iss") != self.issuer:
            raise InvalidToken("the token's issuer is not the project's Firebase Auth")
        user_id = claims.get("sub")
        if not isinstance(user_id, str) or not user_id:
            raise InvalidToken("the token names no user")
        return user_id
