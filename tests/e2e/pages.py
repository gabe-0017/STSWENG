"""Page objects: one class per screen, so the tests read like the steps in the test plan.

The app has no id or data-testid attributes, so elements are found by the text a user
sees (labels, button captions). If a caption changes in App.jsx, update it here only.
"""

import time

from selenium.common.exceptions import StaleElementReferenceException, TimeoutException
from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.select import Select
from selenium.webdriver.support.ui import WebDriverWait

from conftest import BASE_URL, WAIT_SECONDS


def text_is(value):
    """XPath test for an element whose visible text is exactly `value` (spaces trimmed)."""
    return f"normalize-space()={xpath_literal(value)}"


def xpath_literal(value):
    """Quote a string for XPath, even if it holds an apostrophe (e.g. "Ramon's")."""
    if "'" not in value:
        return f"'{value}'"
    if '"' not in value:
        return f'"{value}"'
    parts = value.split("'")
    return "concat(" + ", \"'\", ".join(f"'{p}'" for p in parts) + ")"


class BasePage:
    def __init__(self, driver):
        self.driver = driver
        self.wait = WebDriverWait(driver, WAIT_SECONDS)

    def open(self, route):
        # The app routes with the URL hash, e.g. /#/register
        self.driver.get(f"{BASE_URL}/#/{route}")

    def find(self, xpath):
        return self.wait.until(EC.visibility_of_element_located((By.XPATH, xpath)))

    def click(self, xpath):
        self.wait.until(EC.element_to_be_clickable((By.XPATH, xpath))).click()

    def button(self, caption):
        return f"//button[{text_is(caption)}]"

    def is_present(self, xpath, seconds=0):
        """True if the element shows up within `seconds` (0 = check right now)."""
        if seconds == 0:
            return len(self.driver.find_elements(By.XPATH, xpath)) > 0
        try:
            WebDriverWait(self.driver, seconds).until(
                EC.presence_of_element_located((By.XPATH, xpath)))
            return True
        except TimeoutException:
            return False

    def confirm_dialog(self, button_caption):
        """Click the main button of the app's "Are you sure?" box (role=alertdialog)."""
        self.click(f"//div[@role='alertdialog']//button[{text_is(button_caption)}]")


class RegisterPage(BasePage):
    def open_page(self):
        self.open("register")
        self.find("//h2[normalize-space()='Create a registration request']")
        return self

    def field(self, label):
        """The input or select right after a visible label, e.g. field("Full name")."""
        return self.find(
            f"//label[{text_is(label)}]/following-sibling::*[self::input or self::select][1]")

    def choose_type(self, kind):
        caption = "Senior Citizen" if kind == "SC" else "Person with Disability"
        self.click(f"//button[contains(@class,'role-option')][.//span[{text_is(caption)}]]")
        self.find(f"//button[contains(@class,'role-option') and contains(@class,'selected')]"
                  f"[.//span[{text_is(caption)}]]")

    def type_into(self, label, value):
        box = self.field(label)
        box.clear()
        box.send_keys(value)

    def set_date(self, label, iso_date):
        """Typing into <input type=date> depends on the computer's date format, so set the
        value directly and tell React about it, the same way a real change event would."""
        box = self.field(label)
        self.driver.execute_script(
            """
            const input = arguments[0];
            const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
            setter.call(input, arguments[1]);
            input.dispatchEvent(new Event('input', { bubbles: true }));
            """,
            box, iso_date)

    def fill(self, person, kind, classification_label="Visual Disability", skip=()):
        """Fill every field from `person`, leaving out the labels listed in `skip`."""
        values = {
            "Full name": person["fullName"],
            "Government ID number": person["govIdNumber"],
            "Home address": person["address"],
            "Contact number (optional)": person["contactNumber"],
            "Email address": person["email"],
            "Password (8+ characters)": person["password"],
        }
        for label, value in values.items():
            if label not in skip:
                self.type_into(label, value)
        if "Date of birth" not in skip:
            self.set_date("Date of birth", person["birthDate"])
        Select(self.field("Local office (LGU)")).select_by_value(person["lguCode"])
        if kind == "PWD" and "Disability classification" not in skip:
            Select(self.field("Disability classification")).select_by_visible_text(classification_label)

    def press_submit(self):
        self.click("//form//button[@type='submit']")

    def submit_and_confirm(self):
        self.press_submit()
        self.find("//div[@role='alertdialog']//h2[normalize-space()='Submit your application?']")
        self.confirm_dialog("Yes, submit")

    def wait_for_success(self):
        # Signing up, logging in and saving can take a while on a sleeping server
        return self.find("//div[contains(@class,'success-panel')]/h3[normalize-space()='Application submitted']")

    def form_error(self):
        alerts = self.driver.find_elements(By.XPATH, "//p[contains(@class,'form-error')]")
        return alerts[0].text if alerts else ""

    def go_to_dashboard(self):
        self.click(self.button("Go to my dashboard"))
        return CitizenDashboard(self.driver)


class LoginPage(BasePage):
    LOGGED_IN = "//aside//button[contains(normalize-space(),'Log out')]"
    ERROR = "//p[contains(@class,'form-error')]"

    def log_in(self, email, password):
        self.open("login")
        self.find("//h2[normalize-space()='Log in to your portal']")
        self.driver.find_element(By.ID, "email").send_keys(email)
        self.driver.find_element(By.ID, "password").send_keys(password)
        for attempt in range(2):
            self.click("//form//button[@type='submit']")
            # Either the dashboard opens (sidebar with "Log out") or an error appears
            self.wait.until(EC.any_of(
                EC.presence_of_element_located((By.XPATH, self.LOGGED_IN)),
                EC.presence_of_element_located((By.XPATH, self.ERROR))))
            if self.is_present(self.LOGGED_IN):
                return
            error = self.driver.find_element(By.XPATH, self.ERROR).text
            # The server allows 10 logins a minute per address; wait once if we hit that
            if "Too many attempts" in error and attempt == 0:
                time.sleep(61)
                continue
            raise AssertionError(f"Login as {email} failed: {error}")


class Dashboard(BasePage):
    def open_tab(self, name):
        self.click(f"//aside//button[contains(@class,'side-link')][{text_is(name)}]")

    def log_out(self):
        self.click("//aside//button[contains(normalize-space(),'Log out')]")
        self.confirm_dialog("Log out")
        self.wait.until(EC.invisibility_of_element_located((By.XPATH, "//aside")))


class CitizenDashboard(Dashboard):
    def application_card(self, type_label):
        """The card on the citizen Overview for one ID type ("Senior Citizen" or "PWD")."""
        return self.find(
            f"//div[contains(@class,'registration-card')]"
            f"[.//div[contains(@class,'status-row')]/b[{text_is(type_label + ' ID')}]]")

    def status_of(self, type_label):
        card = self.application_card(type_label)
        return card.find_element(By.CSS_SELECTOR, ".status-pill").text.strip()

    def card_value(self, type_label, row_label):
        card = self.application_card(type_label)
        rows = card.find_elements(
            By.XPATH, f".//div[contains(@class,'oversight-row')][span[{text_is(row_label)}]]/b")
        return rows[0].text.strip() if rows else None


class LguDashboard(Dashboard):
    # What every row shows once a filter's list has loaded, and the message for an empty list
    FILTERS = {
        "Pending": ("Pending review", "All caught up. No applications are waiting for review."),
        "Approved": ("Approved", "No applications match this filter."),
        "Not approved": ("Not approved", "No applications match this filter."),
        "Revoked": ("Revoked", "No applications match this filter."),
    }

    def patient_wait(self):
        # The list re-renders while we read it; a vanished element just means "look again"
        return WebDriverWait(self.driver, WAIT_SECONDS, ignored_exceptions=[StaleElementReferenceException])

    def show_filter(self, label):
        """Click a status chip on the Applications tab: Pending, Approved, Not approved, Revoked, All."""
        self.click(f"//div[@aria-label='Filter by status']/button[{text_is(label)}]")
        self.find(f"//div[@aria-label='Filter by status']/button[contains(@class,'active')][{text_is(label)}]")
        self.wait_for_list()
        # The app keeps showing the OLD list until the new one arrives from the server,
        # so wait until every row (or the empty message) belongs to the chosen filter.
        if label in self.FILTERS:
            pill, empty = self.FILTERS[label]
            self.patient_wait().until(lambda d: self.list_shows(pill, empty))

    def list_shows(self, pill, empty_message):
        if self.is_present(f"//p[contains(@class,'muted')][{text_is(empty_message)}]"):
            return True
        pills = self.driver.find_elements(By.CSS_SELECTOR, "td[data-label='Status'] .status-pill")
        return bool(pills) and all(p.text.strip() == pill for p in pills)

    def wait_until_gone(self, applicant_name):
        """After a decision the list reloads; wait until the applicant's row disappears."""
        self.patient_wait().until(
            lambda d: not d.find_elements(By.XPATH, self.row_xpath(applicant_name)))

    def wait_for_list(self):
        self.wait.until(EC.invisibility_of_element_located(
            (By.XPATH, "//p[normalize-space()='Loading applications…']")))

    def row_xpath(self, applicant_name):
        return f"//table//tr[td[@data-label='Applicant']/b[{text_is(applicant_name)}]]"

    def find_row(self, applicant_name):
        """Look for the applicant on each page of the list, clicking Next as needed.

        Keeps looking until WAIT_SECONDS runs out, because the list on screen can be an
        older one for a moment (e.g. the Overview list right after opening the tab)."""
        deadline = time.time() + WAIT_SECONDS
        while True:
            self.wait_for_list()
            try:
                rows = self.driver.find_elements(By.XPATH, self.row_xpath(applicant_name))
                if rows:
                    return rows[0]
                nxt = self.driver.find_elements(By.XPATH, "//div[@class='pager']/button[normalize-space()='Next']")
                if nxt and nxt[0].is_enabled():
                    # "Page 2 of N" updates instantly, but the rows arrive later: wait until the
                    # current first row is replaced, so we never search the old page twice
                    first_row = self.driver.find_element(By.CSS_SELECTOR, "table tbody tr")
                    nxt[0].click()
                    self.patient_wait().until(EC.staleness_of(first_row))
                    continue
            except StaleElementReferenceException:
                continue  # the list re-rendered while we read it; look again
            if time.time() > deadline:
                return None
            time.sleep(0.5)

    def row_status(self, applicant_name):
        row = self.find_row(applicant_name)
        assert row is not None, f"{applicant_name} is not in the list"
        return row.find_element(By.CSS_SELECTOR, "td[data-label='Status'] .status-pill").text.strip()

    def open_application(self, applicant_name):
        row = self.find_row(applicant_name)
        assert row is not None, f"{applicant_name} is not in the list"
        row.find_element(By.CSS_SELECTOR, "button.table-action").click()
        self.find("//div[@role='dialog']//h2[@id='review-title'][not(normalize-space()='Loading…')]")
        return ReviewDialog(self.driver)

    def flash_message(self):
        return self.find("//div[contains(@class,'demo-banner')]/span").text.strip()


class ReviewDialog(BasePage):
    DIALOG = "//div[@role='dialog' and @aria-labelledby='review-title']"

    def status(self):
        return self.find(f"{self.DIALOG}//div[contains(@class,'oversight-row')][span[normalize-space()='Status']]"
                         f"//span[contains(@class,'status-pill')]").text.strip()

    def dialog_button(self, caption):
        return self.find(f"{self.DIALOG}//button[{text_is(caption)}]")

    def approve(self):
        self.dialog_button("Approve").click()
        self.confirm_dialog("Yes, approve")
        self.wait.until(EC.invisibility_of_element_located((By.XPATH, self.DIALOG)))

    def start_reject(self):
        self.dialog_button("Reject…").click()
        return self.find(f"{self.DIALOG}//textarea[@id='reason']")

    def close(self):
        self.click(f"{self.DIALOG}//button[@aria-label='Close']")
        self.wait.until(EC.invisibility_of_element_located((By.XPATH, self.DIALOG)))
