# CivicCareID PH: Selenium end-to-end tests

Automated browser tests for the five selected test cases (TC01 to TC05). Each test drives a real
Chrome window through the built site, the same way a user would, then checks the result on screen
and (where the test plan asks) in the database through the API.

| Test | File | What it proves |
|---|---|---|
| TC01 | `test_registration.py` | A valid Senior Citizen application is submitted and shows as Pending on the applicant's dashboard |
| TC02 | `test_registration.py` | Same for a PWD application, including the disability classification |
| TC03 | `test_registration.py` | With a required field empty, the form is blocked, no confirmation appears and no account or application is saved (runs twice: Full name empty, Government ID empty) |
| TC04 | `test_lgu_review.py` | LGU staff approve a pending application: it leaves Pending, appears under Approved, is `APPROVED` with an ID number in the database, and the applicant sees it on their dashboard |
| TC05 | `test_lgu_review.py` | With an empty or blank rejection reason, "Confirm rejection" stays disabled; the application stays Pending with no reason saved |

`pages.py` holds one class per screen (registration, login, LGU dashboard, review dialog, citizen
dashboard). If a button caption changes in `App.jsx`, update it there.

## Setup (once)

```bash
cd tests/e2e
python -m venv .venv
source .venv/bin/activate        # Windows: .venv\Scripts\activate
pip install -r requirements.txt
```

You need Google Chrome installed. Selenium downloads a matching ChromeDriver by itself.

## Run against a local build

1. Start Postgres: `docker compose up -d` (repo root)
2. Start the backend with the `dev` profile, which seeds the demo LGU account (`lgu@civiccare.test` / `Demo1234!`):
   `cd backend && SPRING_PROFILES_ACTIVE=dev ./gradlew bootRun`
3. Start the frontend dev server, which forwards `/api` to the backend: `cd frontend && npm run dev`
4. Run:

```bash
BASE_URL=http://localhost:5173 pytest
```

(If you run the built Docker image instead, the site and API are both on port 8080, so plain `pytest` works.)

## Run against the deployed Render site

```bash
BASE_URL=https://<your-render-url> \
LGU_EMAIL=<an LGU_STAFF account> LGU_PASSWORD=<its password> \
WAIT_SECONDS=120 \
pytest
```

`WAIT_SECONDS=120` covers the free instance waking up. The tests create synthetic people named
`Selenium SC Tester …` / `Selenium PWD Tester …` with `@example.com` emails, and leave them in the database.

## Useful options

| Variable | Default | Meaning |
|---|---|---|
| `BASE_URL` | `http://localhost:8080` | Site to test |
| `LGU_EMAIL`, `LGU_PASSWORD` | dev demo account | LGU staff login for TC04 and TC05 |
| `HEADLESS` | `1` | `HEADLESS=0` opens a visible browser so you can watch |
| `WAIT_SECONDS` | `20` | How long to wait for the page before failing |
| `CHROME_BINARY`, `CHROMEDRIVER` | auto | Paths, only if Selenium can't find Chrome or download a driver |

Run one test: `pytest -k tc04`. The server allows 10 logins per minute per address; the suite stays
at that limit and waits a minute once if it hits it.
