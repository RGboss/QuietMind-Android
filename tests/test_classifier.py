import pytest

from app.classifier import classify_notification


@pytest.mark.parametrize(
    ("title", "body", "app_name", "expected_category", "expected_priority"),
    [
        ("URGENT: Server down", "Action required immediately", "Ops", "urgent", "high"),
        ("Invoice payment due today", "Please confirm the bank transfer", "Mail", "finance", "medium"),
        ("Team meeting tomorrow", "Project review with the client", "Calendar", "work", "medium"),
        ("Alex liked your post", "Your friend replied to your comment", "Social", "social", "medium"),
        ("Flash sale this weekend", "Use coupon SAVE20 for a discount", "Shop", "promotions", "low"),
        ("Battery update available", "Storage cleanup and backup suggested", "System", "system", "low"),
        ("Hello there", "Just checking in", "Chat", "other", "low"),
        ("Payment failed", "Your card was declined", "Bank", "finance", "high"),
    ],
)
def test_classification_is_deterministic(
    title, body, app_name, expected_category, expected_priority
):
    result = classify_notification(title=title, body=body, app_name=app_name)
    assert result.category == expected_category
    assert result.priority == expected_priority
    assert result.source == "keyword_fallback"
    if expected_category != "other":
        assert result.matched_keywords


def test_empty_notification_falls_back_to_other():
    result = classify_notification(title="", body="", app_name="")
    assert result.category == "other"
    assert result.priority == "low"
    assert result.matched_keywords == []


def test_title_keywords_outweigh_body_keywords():
    result = classify_notification(
        title="Invoice payment attached",
        body="meeting project report",
        app_name="Mail",
    )
    assert result.category == "finance"


def test_classification_is_case_insensitive():
    lower = classify_notification(title="urgent refund request")
    upper = classify_notification(title="URGENT REFUND REQUEST")
    assert lower == upper
    assert lower.category == "urgent"
    assert lower.priority == "high"
