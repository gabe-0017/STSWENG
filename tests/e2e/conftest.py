"""Shared setup for the Selenium tests: settings, the browser, and a small API client.

Settings come from environment variables so the same tests run against a local build
or the deployed Render site:

    BASE_URL        site to test (default http://localhost:8080)
    LGU_EMAIL       an LGU_STAFF account (default: the dev-profile demo account)
    LGU_PASSWORD    its password (default: the dev-profile demo password)
    HEADLESS        "0" to watch the browser, anything else runs it hidden (default)
    WAIT_SECONDS    how long to wait for the page to react (default 20; use 90+ for a sleeping Render)
    CHROME_BINARY   optional path to Chrome, if Selenium can't find it on its own
    CHROMEDRIVER    optional path to chromedriver, if Selenium Manager can't download one
"""

import json
import os
import time
import urllib.error
import urllib.request
import uuid
from datetime import date

import pytest
from selenium import webdriver
from selenium.webdriver.chrome.service import Service

BASE_URL = os.environ.get("BASE_URL", "http://localhost:8080").rstrip("/")
API_URL = BASE_URL + "/api/v1"
LGU_EMAIL = os.environ.get("LGU_EMAIL", "lgu@civiccare.test")
LGU_PASSWORD = os.environ.get("LGU_PASSWORD", "Demo1234!")
WAIT_SECONDS = int(os.environ.get("WAIT_SECONDS", "20"))
TEST_PASSWORD = "Selenium123!"


# ---------------------------------------------------------------------------
# Test data: every test makes its own people, so tests never depend on each other
# ---------------------------------------------------------------------------

def unique_suffix():
    return uuid.uuid4().hex[:8]


def make_applicant(kind="SC"):
    """Synthetic applicant. Seniors are 70; PWD applicants are 35 (any age is allowed)."""
    s = unique_suffix()
    years_old = 70 if kind == "SC" else 35
    today = date.today()
    return {
        "fullName": f"Selenium {kind} Tester {s}",
        "birthDate": date(today.year - years_old, 1, 15).isoformat(),
        "address": "123 Test Street, Barangay Uno, Quezon City",
        "contactNumber": "09171234567",
        "govIdNumber": f"SEL{s.upper()}",
        "lguCode": "QC-OSCA",
        "email": f"selenium-{kind.lower()}-{s}@example.com",
        "password": TEST_PASSWORD,
    }


# ---------------------------------------------------------------------------
# Small API client (no extra libraries). Used only to set up data and to check
# what was saved, never to do the step being tested.
# ---------------------------------------------------------------------------

class ApiError(Exception):
    def __init__(self, status, body):
        super().__init__(f"HTTP {status}: {body}")
        self.status = status
        self.body = body


def api(path, method="GET", body=None, token=None):
    """Call the backend and return the parsed JSON. Waits once if rate-limited (HTTP 429)."""
    for attempt in range(2):
        req = urllib.request.Request(API_URL + path, method=method)
        if body is not None:
            req.data = json.dumps(body).encode()
            req.add_header("Content-Type", "application/json")
        if token:
            req.add_header("Authorization", f"Bearer {token}")
        try:
            with urllib.request.urlopen(req, timeout=WAIT_SECONDS) as res:
                text = res.read().decode()
                return json.loads(text) if text else None
        except urllib.error.HTTPError as err:
            text = err.read().decode()
            if err.code == 429 and attempt == 0:
                time.sleep(int(err.headers.get("Retry-After", "60")))
                continue
            raise ApiError(err.code, text) from None


def api_login(email, password):
    return api("/auth/login", "POST", {"email": email, "password": password})["accessToken"]


@pytest.fixture(scope="session")
def lgu_token():
    """One LGU API login for the whole run (login is limited to 10 per minute)."""
    return api_login(LGU_EMAIL, LGU_PASSWORD)


@pytest.fixture
def pending_application():
    """A fresh citizen with one Senior Citizen application waiting for review.

    Created through the API so the LGU tests start from a known pending record
    without depending on the registration tests.
    """
    person = make_applicant("SC")
    api("/auth/signup", "POST", {
        "email": person["email"], "password": person["password"], "fullName": person["fullName"],
    })
    token = api_login(person["email"], person["password"])
    created = api("/registrations", "POST", {
        "recordType": "SC",
        "disabilityClassification": None,
        "fullName": person["fullName"],
        "birthDate": person["birthDate"],
        "address": person["address"],
        "contactNumber": person["contactNumber"],
        "govIdNumber": person["govIdNumber"],
        "lguCode": person["lguCode"],
    }, token=token)
    assert created["status"] == "SUBMITTED"
    return {**person, "id": created["id"], "token": token}


# ---------------------------------------------------------------------------
# Browser
# ---------------------------------------------------------------------------

@pytest.fixture
def driver():
    """A fresh Chrome per test. The app keeps its login in sessionStorage, so a new browser
    always starts logged out."""
    options = webdriver.ChromeOptions()
    if os.environ.get("HEADLESS", "1") != "0":
        options.add_argument("--headless=new")
    options.add_argument("--window-size=1366,900")  # desktop layout (sidebar visible)
    options.add_argument("--no-sandbox")
    options.add_argument("--disable-dev-shm-usage")
    if os.environ.get("CHROME_BINARY"):
        options.binary_location = os.environ["CHROME_BINARY"]

    service = Service(os.environ["CHROMEDRIVER"]) if os.environ.get("CHROMEDRIVER") else Service()
    browser = webdriver.Chrome(options=options, service=service)
    yield browser
    browser.quit()
