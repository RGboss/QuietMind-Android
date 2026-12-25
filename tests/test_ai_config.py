import pytest
from pydantic import ValidationError

from app.config import AISettings


def test_default_settings_are_offline_and_unconfigured():
    settings = AISettings.from_env({})
    assert settings.provider == "openrouter"
    assert settings.api_key is None
    assert settings.is_configured is False
    assert settings.base_url == "https://openrouter.ai/api/v1"
    assert ":free" in settings.model
    assert settings.enabled is True


def test_settings_from_primary_environment_variables():
    settings = AISettings.from_env(
        {
            "LLM_API_KEY": "  test-key  ",
            "LLM_BASE_URL": "https://llm.example.com/v1/",
            "LLM_MODEL": "free-model",
            "LLM_TIMEOUT_SECONDS": "12.5",
            "LLM_MAX_TOKENS": "256",
            "LLM_TEMPERATURE": "0.1",
        }
    )
    assert settings.api_key == "test-key"
    assert settings.base_url == "https://llm.example.com/v1"
    assert settings.model == "free-model"
    assert settings.timeout_seconds == 12.5
    assert settings.max_tokens == 256
    assert settings.temperature == 0.1
    assert settings.is_configured is True


def test_settings_support_ai_aliases_and_provider_specific_keys():
    settings = AISettings.from_env(
        {"AI_API_KEY": "key", "AI_BASE_URL": "https://alt.example/v1", "AI_MODEL": "m"}
    )
    assert settings.api_key == "key"
    assert settings.base_url == "https://alt.example/v1"
    assert settings.model == "m"

    groq = AISettings.from_env({"GROQ_API_KEY": "gsk-test"})
    assert groq.provider == "groq"
    assert groq.api_key == "gsk-test"
    assert "api.groq.com" in groq.base_url
    assert groq.is_configured is True

    openrouter = AISettings.from_env({"OPENROUTER_API_KEY": "or-test"})
    assert openrouter.provider == "openrouter"
    assert openrouter.api_key == "or-test"


def test_settings_can_be_disabled_while_key_is_present():
    settings = AISettings.from_env({"LLM_API_KEY": "key", "LLM_ENABLED": "false"})
    assert settings.enabled is False
    assert settings.is_configured is False

    settings = AISettings.from_env({"LLM_API_KEY": "key", "AI_ENABLED": "true"})
    assert settings.is_configured is True


def test_blank_api_key_normalizes_to_none():
    settings = AISettings(api_key="   ")
    assert settings.api_key is None
    assert settings.is_configured is False


@pytest.mark.parametrize(
    "values",
    [
        {"base_url": "ftp://example.com"},
        {"base_url": "not-a-url"},
        {"model": ""},
        {"model": "   "},
        {"timeout_seconds": 0},
        {"timeout_seconds": -1},
        {"timeout_seconds": 121},
        {"timeout_seconds": "not-a-number"},
        {"max_tokens": 0},
        {"max_tokens": 9000},
        {"temperature": -0.1},
        {"temperature": 2.1},
        {"api_key": "x" * 4097},
    ],
)
def test_invalid_settings_raise_validation_errors(values):
    with pytest.raises(ValidationError):
        AISettings(**values)


def test_invalid_environment_values_raise_validation_errors():
    with pytest.raises(ValidationError):
        AISettings.from_env({"LLM_BASE_URL": "file:///tmp/key"})
    with pytest.raises(ValidationError):
        AISettings.from_env({"LLM_TIMEOUT_SECONDS": "0"})
    with pytest.raises(ValidationError):
        AISettings.from_env({"LLM_MAX_TOKENS": "many"})
    with pytest.raises(ValidationError):
        AISettings.from_env({"LLM_ENABLED": "sometimes"})


def test_unknown_provider_falls_back_to_openrouter_defaults():
    settings = AISettings.from_env({"LLM_PROVIDER": "custom-free"})
    assert settings.provider == "custom-free"
    assert settings.base_url == "https://openrouter.ai/api/v1"
    assert ":free" in settings.model
