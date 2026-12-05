"""TC01-TC03: submitting Senior Citizen and PWD applications, and form validation."""

import pytest

from conftest import ApiError, api_login, make_applicant
from pages import RegisterPage


def test_tc01_senior_citizen_application_submission(driver):
    """TC01 (positive): a valid Senior Citizen application is submitted and is Pending."""
    person = make_applicant("SC")

    # Steps 1-4: open registration, pick Senior Citizen, fill valid details, submit
    page = RegisterPage(driver).open_page()
    page.choose_type("SC")
    page.fill(person, "SC")
    page.submit_and_confirm()

    # Confirmation is shown
    page.wait_for_success()
    assert page.form_error() == ""

    # The application is stored and its status is Pending (read back from the server
    # on the citizen's dashboard, not from what the form remembers)
    dashboard = page.go_to_dashboard()
    assert dashboard.status_of("Senior Citizen") == "Pending review"
    assert dashboard.card_value("Senior Citizen", "Local office") == person["lguCode"]


def test_tc02_pwd_application_submission(driver):
    """TC02 (positive): a valid PWD application is submitted and is Pending."""
    person = make_applicant("PWD")

    page = RegisterPage(driver).open_page()
    page.choose_type("PWD")
    page.fill(person, "PWD", classification_label="Visual Disability")
    page.submit_and_confirm()

    page.wait_for_success()
    assert page.form_error() == ""

    dashboard = page.go_to_dashboard()
    assert dashboard.status_of("PWD") == "Pending review"
    assert dashboard.card_value("PWD", "Disability classification") == "Visual Disability"


# Two variants keep the whole run under the server's 10-logins-a-minute limit
@pytest.mark.parametrize("left_empty", ["Full name", "Government ID number"])
def test_tc03_registration_form_validation(driver, left_empty):
    """TC03 (negative): with a required field empty, nothing is submitted or saved."""
    person = make_applicant("SC")

    page = RegisterPage(driver).open_page()
    page.choose_type("SC")
    page.fill(person, "SC", skip=(left_empty,))
    page.press_submit()

    # The browser blocks the form: the empty field is flagged as invalid...
    empty_box = page.field(left_empty)
    assert driver.execute_script("return arguments[0].validity.valueMissing;", empty_box)
    assert driver.execute_script("return arguments[0].form.checkValidity();", empty_box) is False

    # ...so the "Submit your application?" box never opens and no success message appears
    assert not page.is_present("//div[@role='alertdialog']", seconds=2)
    assert not page.is_present("//h3[normalize-space()='Application submitted']")

    # Nothing was saved: the account (and so any application) was never created
    with pytest.raises(ApiError) as failed:
        api_login(person["email"], person["password"])
    assert failed.value.status == 401
