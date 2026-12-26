from pydantic import AwareDatetime, BaseModel, Field


class AgentSessionCreate(BaseModel):
    title: str = "New Chat"
    model: str = "gemini-4-neon-high"
    mode: str = "hybrid"


class AgentSessionPatch(BaseModel):
    title: str | None = None
    model: str | None = None
    mode: str | None = None
    pinned: bool | None = None
    archived: bool | None = None


class AgentSessionOut(BaseModel):
    id: str
    agy_conversation_id: str | None = None
    kind: str
    cron_job_id: str | None = None
    title: str
    status: str
    model: str
    mode: str
    pinned: bool
    archived: bool
    created_at: AwareDatetime
    updated_at: AwareDatetime


class AgentMessageIn(BaseModel):
    content: str = Field(min_length=1, max_length=32000)


class AgentMessageOut(BaseModel):
    id: str
    session_id: str
    role: str
    content: str
    thoughts: list[str] = Field(default_factory=list)
    tool_calls: list[dict] = Field(default_factory=list)
    created_at: AwareDatetime


class AgentApprovalOut(BaseModel):
    id: str
    session_id: str
    tool_name: str
    tool_args: dict = Field(default_factory=dict)
    summary: str
    risk_level: str
    status: str
    expires_at: AwareDatetime
    created_at: AwareDatetime
    resolved_at: AwareDatetime | None = None


class AgentApprovalResolveIn(BaseModel):
    action: str


class AgentCronCreate(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    cron_expr: str = Field(min_length=5, max_length=64)
    timezone: str = "Asia/Jakarta"
    prompt: str = Field(min_length=1, max_length=16000)
    model: str = "gemini-4-neon-high"
    enabled: bool = True
    approval_policy: str = "safe_only"


class AgentCronPatch(BaseModel):
    name: str | None = None
    cron_expr: str | None = None
    timezone: str | None = None
    prompt: str | None = None
    model: str | None = None
    enabled: bool | None = None
    approval_policy: str | None = None


class AgentCronOut(BaseModel):
    id: str
    name: str
    cron_expr: str
    timezone: str
    prompt: str
    model: str
    enabled: bool
    approval_policy: str
    last_run_at: AwareDatetime | None = None
    last_status: str | None = None
    next_run_at: AwareDatetime | None = None


class AgentSummaryItemsOut(BaseModel):
    files_changed: list[str]
    artifacts: list[str]


class AgentFilePreviewOut(BaseModel):
    path: str
    content: str
    truncated: bool = False


class AgentStatusOut(BaseModel):
    daemon_configured: bool
    auth_state: str
    active_runs: int
    pending_approvals: int
    quota_message: str | None = None


class AgentModelOut(BaseModel):
    id: str
    name: str
    family: str
