"""TC04-TC05: LGU staff approving a pending application, and refusing a rejection with no reason."""

from conftest import LGU_EMAIL, LGU_PASSWORD, api
from pages import CitizenDashboard, LguDashboard, LoginPage


def open_pending_list(driver):
    """Steps 1-2: log in as LGU staff, open the Applications tab (it starts on Pending)."""
    LoginPage(driver).log_in(LGU_EMAIL, LGU_PASSWORD)
    lgu = LguDashboard(driver)
    lgu.open_tab("Applications")
    lgu.show_filter("Pending")
    return lgu


def test_tc04_lgu_approves_pending_application(driver, pending_application, lgu_token):
    """TC04 (positive): approving moves the application from Pending to Approved everywhere."""
    name = pending_application["fullName"]
    lgu = open_pending_list(driver)

    # Step 3: the application is in the Pending list
    assert lgu.row_status(name) == "Pending review"

    # Step 4: open it and approve
    dialog = lgu.open_application(name)
    assert dialog.status() == "Pending review"
    dialog.approve()
    assert lgu.flash_message() == f"Approved {name}'s Senior Citizen application."

    # The LGU list is updated: gone from Pending, listed under Approved
    lgu.wait_until_gone(name)
    lgu.show_filter("Approved")
    assert lgu.row_status(name) == "Approved"

    # The database holds the new status and an ID card was issued
    saved = api(f"/registrations/{pending_application['id']}", token=lgu_token)
    assert saved["status"] == "APPROVED"
    assert saved["idCard"]["cardNumber"]

    # The applicant's own dashboard shows it too
    lgu.log_out()
    LoginPage(driver).log_in(pending_application["email"], pending_application["password"])
    citizen = CitizenDashboard(driver)
    assert citizen.status_of("Senior Citizen") == "Approved"
    assert citizen.card_value("Senior Citizen", "ID number") == saved["idCard"]["cardNumber"]


def test_tc05_lgu_cannot_reject_without_reason(driver, pending_application, lgu_token):
    """TC05 (negative): a rejection with an empty reason can't be confirmed; nothing changes."""
    name = pending_application["fullName"]
    lgu = open_pending_list(driver)

    # Steps 3-4: open the pending application and start a rejection
    dialog = lgu.open_application(name)
    reason_box = dialog.start_reject()

    # Step 5-6: with the reason empty (or only spaces), "Confirm rejection" stays disabled
    confirm = dialog.dialog_button("Confirm rejection")
    assert reason_box.get_attribute("value") == ""
    assert not confirm.is_enabled()
    reason_box.send_keys("   ")
    assert not confirm.is_enabled()

    # Pressing it anyway does nothing: the dialog stays open and the status is unchanged
    driver.execute_script("arguments[0].click();", confirm)
    assert dialog.status() == "Pending review"

    dialog.dialog_button("Cancel").click()
    dialog.close()

    # Still Pending in the list, so it remains available for review
    assert lgu.row_status(name) == "Pending review"
    assert not lgu.is_present("//div[contains(@class,'demo-banner')]")  # no "Rejected ..." message

    # And in the database: not rejected, no reason saved
    saved = api(f"/registrations/{pending_application['id']}", token=lgu_token)
    assert saved["status"] == "SUBMITTED"
    assert saved["reason"] is None
