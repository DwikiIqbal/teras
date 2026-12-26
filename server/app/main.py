import asyncio
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app import __version__
from app.agent.bridge import AgentBridge
from app.agent.cron import CronScheduler
from app.agent.laptop_store import LaptopStore
from app.agent.mcp import mcp_router
from app.config import Settings, get_settings
from app.db import make_engine
from app.hermes.mcp_server import build_mcp
from app.routers import agent, assets, entries, inbox, goals, health, hermes, investments, keep, laptop, llm, preferences, raw, receipts, review, summary, tasks, transactions, wallets, scans, server_status


@asynccontextmanager
async def _lifespan(app: FastAPI):
    cron_task = None
    if app.state.settings.agent_runner_url:
        scheduler = CronScheduler(engine=app.state.engine, bridge=app.state.agent_bridge)
        cron_task = asyncio.create_task(scheduler.run_forever())
    try:
        async with app.state.mcp.session_manager.run():
            yield
    finally:
        if cron_task:
            cron_task.cancel()


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or get_settings()
    app = FastAPI(
        title="Pusat Pribadi",
        version=__version__,
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
        lifespan=_lifespan,
    )
    app.state.settings = settings
    app.state.engine = make_engine(settings.database_url, pool_pre_ping=True)
    app.state.agent_bridge = AgentBridge(settings=settings, engine=app.state.engine)
    app.state.laptop_store = LaptopStore()
    mcp, mcp_asgi = build_mcp(app.state)
    app.state.mcp = mcp
    app.mount("/mcp", mcp_asgi)
    app.include_router(health.router)
    app.include_router(agent.router)
    app.include_router(laptop.router)
    app.include_router(mcp_router)
    app.include_router(hermes.router)
    app.include_router(llm.router)
    app.include_router(scans.router)
    app.include_router(raw.router)
    app.include_router(tasks.router)
    app.include_router(entries.router)
    app.include_router(receipts.router)
    app.include_router(summary.router)
    app.include_router(transactions.router)
    app.include_router(goals.router)
    app.include_router(investments.router)
    app.include_router(review.router)
    app.include_router(assets.router)
    app.include_router(inbox.router)
    app.include_router(wallets.router)
    app.include_router(server_status.router)
    app.include_router(keep.router)
    app.include_router(preferences.router)
    return app
