import pytest
from fastapi.testclient import TestClient
from sqlalchemy.orm import Session
from sqlalchemy.pool import StaticPool

from app.config import Settings
from app.db import get_session, make_engine
from app.main import create_app
from app.models import Base, seed_reference_data


@pytest.fixture
def settings():
    return Settings(api_token="test-token", agent_internal_secret="test-internal-secret")


@pytest.fixture
def hermes_settings():
    return Settings(
        api_token="test-token",
        hermes_tool_token="tool-token",
        hermes_api_key="h-key",
        llm_api_key="k9",
    )


@pytest.fixture
def engine():
    eng = make_engine("sqlite+pysqlite:///:memory:", poolclass=StaticPool)
    Base.metadata.create_all(eng)
    with Session(eng) as s:
        seed_reference_data(s)
    yield eng
    eng.dispose()


@pytest.fixture
def session(engine):
    with Session(engine) as s:
        yield s


@pytest.fixture
def client(settings, engine):
    app = create_app(settings)
    app.state.engine = engine
    app.state.agent_bridge.engine = engine

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    with TestClient(app) as c:
        yield c


@pytest.fixture
def auth():
    return {"Authorization": "Bearer test-token"}
