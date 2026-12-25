import pytest

from app.privacy import (
    REDACTED_BANK_ACCOUNT,
    REDACTED_CARD,
    REDACTED_CVV,
    REDACTED_OTP,
    REDACTED_TOKEN,
    PrivacyRedactor,
    contains_sensitive_data,
    redact_messages,
    redact_messages_with_report,
    redact_text,
    redact_text_with_report,
    redact_value,
)


@pytest.mark.parametrize(
    ("text", "secret", "marker"),
    [
        ("Your OTP is 482913. Do not share it.", "482913", REDACTED_OTP),
        ("OTP: 123456", "123456", REDACTED_OTP),
        ("Your verification code is 7788", "7788", REDACTED_OTP),
        ("102938 is your one-time password", "102938", REDACTED_OTP),
        ("passcode: 135790", "135790", REDACTED_OTP),
        ("Login code - 4821", "4821", REDACTED_OTP),
    ],
)
def test_redacts_otps(text, secret, marker):
    result = redact_text_with_report(text)
    assert secret not in result.text
    assert marker in result.text
    assert result.redacted is True
    assert result.counts["otp"] >= 1


@pytest.mark.parametrize(
    ("text", "secrets"),
    [
        (
            "Card number 4111 1111 1111 1111 was charged",
            ["4111 1111 1111 1111"],
        ),
        ("Debit card 5500-0000-0000-0004 declined", ["5500-0000-0000-0004"]),
        ("Credit card 378282246310005", ["378282246310005"]),
        ("Payment card 4111111111111111", ["4111111111111111"]),
    ],
)
def test_redacts_credit_and_debit_card_numbers(text, secrets):
    result = redact_text(text)
    assert REDACTED_CARD in result
    for secret in secrets:
        assert secret not in result
    assert "4111" not in result
    assert "5500" not in result
    assert "378282" not in result


@pytest.mark.parametrize(
    "text",
    [
        "CVV 123",
        "CVV: 9876",
        "CVC - 321",
        "card security code 654",
        "card verification value: 4567",
    ],
)
def test_redacts_cvvs(text):
    result = redact_text_with_report(text)
    assert REDACTED_CVV in result.text
    assert result.counts["cvv"] == 1
    for digit in ("123", "9876", "321", "654", "4567"):
        assert f" {digit}" not in result.text
        assert f": {digit}" not in result.text


def test_redacts_card_and_cvv_together_while_preserving_expiry():
    text = "Card 4111 1111 1111 1111 expires 12/29 and CVV is 737"
    result = redact_text(text)
    assert REDACTED_CARD in result
    assert REDACTED_CVV in result
    assert "4111" not in result
    assert "737" not in result
    assert "12/29" in result


@pytest.mark.parametrize(
    "text",
    [
        "Bank account number: 1234567890",
        "Account no. 00112233",
        "Acct 987654321012",
        "a/c: 12345678",
        "IBAN DE89 3704 0044 0532 0130 00",
        "Send it to GB82WEST12345698765432",
    ],
)
def test_redacts_bank_account_numbers_and_ibans(text):
    result = redact_text_with_report(text)
    assert REDACTED_BANK_ACCOUNT in result.text
    assert result.counts["bank_account"] >= 1
    for token in (
        "1234567890",
        "00112233",
        "987654321012",
        "12345678",
        "DE89",
        "GB82",
    ):
        assert token not in result.text


@pytest.mark.parametrize(
    ("text", "secret"),
    [
        ("Authorization: Bearer abcdefghijklmnop123456", "abcdefghijklmnop123456"),
        ("api_key=sk-or-v1-abcdefghijk123456", "sk-or-v1-abcdefghijk123456"),
        ("api_key: sk-proj-abcdefghijk123456", "sk-proj-abcdefghijk123456"),
        ("password=hunter2!", "hunter2!"),
        ('password="correct horse battery staple"', "correct horse battery staple"),
        ("secret: super-secret-value", "super-secret-value"),
        ("token=topsecretvalue123", "topsecretvalue123"),
        ("https://example.com/cb?token=supersecret123&ok=1", "supersecret123"),
        ("ghp_abcdefghijklmnopqrstuvwxyz123456", "ghp_"),
        ("github_pat_abcdefghijklmnopqrstuvwxyz123456", "github_pat_"),
        ("xoxb-1234567890-abcdefghij", "xoxb-"),
        ("AKIAIOSFODNN7EXAMPLE", "AKIA"),
        (
            "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcdefghijk",
            "eyJhbGci",
        ),
        (
            "-----BEGIN RSA PRIVATE KEY-----\nMIIEowIBAAKCAQEA\n"
            "-----END RSA PRIVATE KEY-----",
            "MIIEowIBAAKCAQEA",
        ),
    ],
)
def test_redacts_sensitive_tokens(text, secret):
    result = redact_text_with_report(text)
    assert secret not in result.text
    assert REDACTED_TOKEN in result.text
    assert result.counts["token"] >= 1


def test_redaction_is_multi_pattern_and_idempotent():
    text = (
        "OTP 482913; card 4111 1111 1111 1111 CVV 123; "
        "account number: 1234567890; Bearer abcdefghijklmnop123456"
    )
    first = redact_text(text)
    for marker in (
        REDACTED_OTP,
        REDACTED_CARD,
        REDACTED_CVV,
        REDACTED_BANK_ACCOUNT,
        REDACTED_TOKEN,
    ):
        assert marker in first
    for secret in (
        "482913",
        "4111",
        "123",
        "1234567890",
        "abcdefghijklmnop123456",
    ):
        assert secret not in first
    assert redact_text(first) == first


@pytest.mark.parametrize(
    "text",
    [
        "Meeting at 2026-01-02 for $1,234.56",
        "Order #12345 was delivered",
        "Your token is expired",
        "Your password is invalid",
        "The session token is expired",
        "Call 555-1234 before 5pm",
        "Hello Alex, see you tomorrow at 10am.",
    ],
)
def test_preserves_benign_text(text):
    report = redact_text_with_report(text)
    assert report.text == text
    assert report.redacted is False
    assert contains_sensitive_data(text) is False


def test_recursive_value_and_message_redaction():
    payload = {
        "title": "Card 4111 1111 1111 1111",
        "nested": [{"body": "OTP is 482913", "safe": "hello"}],
        "count": 3,
    }
    redacted = redact_value(payload)
    assert "4111" not in redacted["title"]
    assert "482913" not in redacted["nested"][0]["body"]
    assert redacted["nested"][0]["safe"] == "hello"
    assert redacted["count"] == 3

    messages = [
        {"role": "system", "content": "You are safe."},
        {
            "role": "user",
            "content": "Account number: 1234567890 password=topsecret123",
        },
    ]
    redacted_messages = redact_messages(messages)
    assert redacted_messages[0]["content"] == "You are safe."
    combined = " ".join(message["content"] for message in redacted_messages)
    assert "1234567890" not in combined
    assert "topsecret123" not in combined
    assert REDACTED_BANK_ACCOUNT in combined
    assert REDACTED_TOKEN in combined


def test_redact_messages_with_report_aggregates_counts():
    messages = [
        {"role": "user", "content": "OTP 482913"},
        {"role": "assistant", "content": [{"type": "text", "text": "CVV 123"}]},
    ]
    redacted, report = redact_messages_with_report(messages)
    assert "482913" not in redacted[0]["content"]
    assert "123" not in redacted[1]["content"][0]["text"]
    assert report.counts == {"otp": 1, "cvv": 1}
    assert report.total == 2


def test_privacy_redactor_wrapper():
    redactor = PrivacyRedactor()
    assert "482913" not in redactor.redact("OTP 482913")
    assert redactor.redact_with_report("CVV: 123").counts == {"cvv": 1}
    assert "4111" not in redactor.redact_value(["4111 1111 1111 1111"])[0]
