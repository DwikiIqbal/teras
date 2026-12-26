"""Scanned documents (spec 2026-12-12 scan dokumen): PDF + thumbnail on disk, one row per scan."""
import datetime as dt
import os
import re
import uuid
from pathlib import Path

from fastapi import APIRouter, Depends, File, Form, HTTPException, Response, UploadFile, status
from fastapi.responses import FileResponse
from pydantic import BaseModel
from sqlalchemy import func, or_, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.auth import get_app_settings, require_token
from app.config import Settings
from app.db import get_session
from app.docs import merge_pdfs
from app.models import ScanDoc, ScanFolder

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])

FOLDERS = ("tugas", "berkas", "pribadi", "lainnya")
MAX_BYTES = 50 * 1024 * 1024
MAX_FOLDER_DEPTH = 5
_SLUG_RE = re.compile(r"[^a-z0-9]+")


class ScanOut(BaseModel):
    id: int
    folder: str
    title: str
    pages: int
    size_bytes: int
    created_at: dt.datetime


class ScanPatch(BaseModel):
    title: str | None = None
    folder: str | None = None


class ScanFolderOut(BaseModel):
    id: int
    name: str
    slug: str
    parent_id: int | None
    path: str
    is_system: bool
    doc_count: int
    child_count: int


class ScanFolderCreate(BaseModel):
    name: str
    parent_id: int | None = None
    parent_path: str | None = None


class ScanFolderPatch(BaseModel):
    name: str | None = None
    parent_id: int | None = None
    move_to_root: bool = False


def _out(d: ScanDoc) -> ScanOut:
    return ScanOut(id=d.id, folder=d.folder, title=d.title, pages=d.pages, size_bytes=d.size_bytes,
                   created_at=d.created_at)


def _norm_path(path: str) -> str:
    return path.strip().strip("/").lower()


def _slugify(name: str) -> str:
    slug = _SLUG_RE.sub("-", name.strip().lower()).strip("-")[:80]
    if not slug:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Nama folder tidak valid")
    return slug


def _path_depth(path: str) -> int:
    return len([part for part in path.split("/") if part])


def resolve_folder(session: Session, path: str) -> ScanFolder:
    norm = _norm_path(path)
    folder = session.scalar(select(ScanFolder).where(ScanFolder.path == norm))
    if folder is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Folder tidak dikenal")
    return folder


def create_folder_row(
    session: Session,
    name: str,
    parent_id: int | None = None,
    parent_path: str | None = None,
    idempotent: bool = False,
) -> ScanFolder:
    clean_name = name.strip()[:80]
    if not clean_name:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Nama folder wajib diisi")
    slug = _slugify(clean_name)

    parent: ScanFolder | None = None
    if parent_id is not None:
        parent = session.get(ScanFolder, parent_id)
        if parent is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Folder induk tidak ditemukan")
    elif parent_path is not None and parent_path.strip():
        parent = resolve_folder(session, parent_path)

    path = f"{parent.path}/{slug}" if parent is not None else slug
    if _path_depth(path) > MAX_FOLDER_DEPTH:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY,
            f"Kedalaman folder maksimal {MAX_FOLDER_DEPTH} level",
        )

    existing = session.scalar(select(ScanFolder).where(ScanFolder.path == path))
    if existing is not None:
        if idempotent:
            return existing
        raise HTTPException(status.HTTP_409_CONFLICT, "Folder sudah ada")

    folder = ScanFolder(
        name=clean_name,
        slug=slug,
        parent_id=parent.id if parent is not None else None,
        path=path,
        is_system=False,
    )
    session.add(folder)
    session.flush()
    return folder


def delete_folder_row(
    session: Session,
    folder: ScanFolder,
    move_docs_to: str | None = None,
) -> int:
    if folder.is_system:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Folder sistem tidak bisa dihapus")

    subtree = list(
        session.scalars(
            select(ScanFolder).where(
                or_(ScanFolder.id == folder.id, ScanFolder.path.like(f"{folder.path}/%"))
            )
        )
    )
    subtree_ids = [f.id for f in subtree]
    subtree_paths = [f.path for f in subtree]
    has_children = len(subtree) > 1

    docs = list(
        session.scalars(
            select(ScanDoc).where(
                or_(ScanDoc.folder_id.in_(subtree_ids), ScanDoc.folder.in_(subtree_paths))
            )
        )
    )

    if (has_children or docs) and move_docs_to is None:
        raise HTTPException(
            status.HTTP_409_CONFLICT,
            "Folder masih berisi dokumen atau subfolder; tentukan move_docs_to",
        )

    moved_count = 0
    if move_docs_to is not None:
        target = resolve_folder(session, move_docs_to)
        if target.id in subtree_ids or target.path == folder.path or target.path.startswith(f"{folder.path}/"):
            raise HTTPException(
                status.HTTP_422_UNPROCESSABLE_ENTITY,
                "Folder tujuan tidak boleh di dalam folder yang dihapus",
            )
        for doc in docs:
            doc.folder = target.path
            doc.folder_id = target.id
        moved_count = len(docs)

    for sf in sorted(subtree, key=lambda x: len(x.path), reverse=True):
        session.delete(sf)
    session.flush()
    return moved_count


def _folder_out(
    folder: ScanFolder,
    doc_counts: dict[str, int],
    child_counts: dict[int, int],
) -> ScanFolderOut:
    return ScanFolderOut(
        id=folder.id,
        name=folder.name,
        slug=folder.slug,
        parent_id=folder.parent_id,
        path=folder.path,
        is_system=folder.is_system,
        doc_count=doc_counts.get(folder.path, 0),
        child_count=child_counts.get(folder.id, 0),
    )


def _single_folder_out(session: Session, folder: ScanFolder) -> ScanFolderOut:
    doc_count = session.scalar(select(func.count()).select_from(ScanDoc).where(ScanDoc.folder == folder.path)) or 0
    child_count = (
        session.scalar(select(func.count()).select_from(ScanFolder).where(ScanFolder.parent_id == folder.id)) or 0
    )
    return ScanFolderOut(
        id=folder.id,
        name=folder.name,
        slug=folder.slug,
        parent_id=folder.parent_id,
        path=folder.path,
        is_system=folder.is_system,
        doc_count=doc_count,
        child_count=child_count,
    )


@router.get("/scan-folders", response_model=list[ScanFolderOut])
def list_scan_folders(session: Session = Depends(get_session)):
    folders = list(session.scalars(select(ScanFolder).order_by(ScanFolder.is_system.desc(), ScanFolder.path.asc())))
    doc_counts = {
        path: n for path, n in session.execute(select(ScanDoc.folder, func.count()).group_by(ScanDoc.folder))
    }
    child_counts = {
        pid: n
        for pid, n in session.execute(
            select(ScanFolder.parent_id, func.count())
            .where(ScanFolder.parent_id.is_not(None))
            .group_by(ScanFolder.parent_id)
        )
    }
    return [_folder_out(f, doc_counts, child_counts) for f in folders]


@router.post("/scan-folders", response_model=ScanFolderOut)
def create_scan_folder(body: ScanFolderCreate, session: Session = Depends(get_session)):
    folder = create_folder_row(
        session,
        name=body.name,
        parent_id=body.parent_id,
        parent_path=body.parent_path,
        idempotent=False,
    )
    session.commit()
    return _single_folder_out(session, folder)


@router.patch("/scan-folders/{folder_id}", response_model=ScanFolderOut)
def patch_scan_folder(folder_id: int, body: ScanFolderPatch, session: Session = Depends(get_session)):
    folder = session.get(ScanFolder, folder_id)
    if folder is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Folder tidak ditemukan")
    if folder.is_system:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Folder sistem tidak bisa diubah")

    if body.name is not None:
        new_name = body.name.strip()[:80]
        if not new_name:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Nama folder wajib diisi")
        new_slug = _slugify(new_name)
    else:
        new_name = folder.name
        new_slug = folder.slug

    if body.move_to_root:
        new_parent = None
    elif body.parent_id is not None:
        new_parent = session.get(ScanFolder, body.parent_id)
        if new_parent is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Folder induk tidak ditemukan")
        if new_parent.id == folder.id or new_parent.path.startswith(f"{folder.path}/"):
            raise HTTPException(
                status.HTTP_422_UNPROCESSABLE_ENTITY,
                "Tidak bisa memindahkan folder ke dalam turunannya sendiri",
            )
    else:
        new_parent = session.get(ScanFolder, folder.parent_id) if folder.parent_id is not None else None

    old_path = folder.path
    new_path = f"{new_parent.path}/{new_slug}" if new_parent is not None else new_slug

    descendants = list(session.scalars(select(ScanFolder).where(ScanFolder.path.like(f"{old_path}/%"))))
    old_depth = _path_depth(old_path)
    max_extra_depth = max((_path_depth(d.path) - old_depth for d in descendants), default=0)
    if _path_depth(new_path) + max_extra_depth > MAX_FOLDER_DEPTH:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY,
            f"Kedalaman folder maksimal {MAX_FOLDER_DEPTH} level",
        )

    if new_path != old_path:
        conflict = session.scalar(select(ScanFolder).where(ScanFolder.path == new_path))
        if conflict is not None and conflict.id != folder.id:
            raise HTTPException(status.HTTP_409_CONFLICT, "Folder sudah ada")

    folder.name = new_name
    folder.slug = new_slug
    folder.parent_id = new_parent.id if new_parent is not None else None
    folder.path = new_path

    if new_path != old_path:
        for doc in session.scalars(
            select(ScanDoc).where(or_(ScanDoc.folder_id == folder.id, ScanDoc.folder == old_path))
        ):
            doc.folder = new_path
            doc.folder_id = folder.id
        for child in descendants:
            old_child_path = child.path
            new_child_path = new_path + old_child_path[len(old_path):]
            child.path = new_child_path
            for doc in session.scalars(
                select(ScanDoc).where(or_(ScanDoc.folder_id == child.id, ScanDoc.folder == old_child_path))
            ):
                doc.folder = new_child_path
                doc.folder_id = child.id

    session.commit()
    return _single_folder_out(session, folder)


@router.delete("/scan-folders/{folder_id}", status_code=204)
def delete_scan_folder(
    folder_id: int,
    move_docs_to: str | None = None,
    session: Session = Depends(get_session),
):
    folder = session.get(ScanFolder, folder_id)
    if folder is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Folder tidak ditemukan")
    delete_folder_row(session, folder, move_docs_to=move_docs_to)
    session.commit()
    return Response(status_code=204)


def _dir(settings: Settings) -> Path:
    d = Path(settings.scan_dir)
    d.mkdir(parents=True, exist_ok=True)
    return d


async def _read(upload: UploadFile, limit: int) -> bytes:
    data = await upload.read(limit + 1)
    if len(data) > limit:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "File terlalu besar (maks 50 MB)")
    return data


def _write(path: Path, data: bytes) -> None:
    tmp = path.with_suffix(path.suffix + f".{uuid.uuid4().hex}.part")
    tmp.write_bytes(data)
    os.replace(tmp, path)


def _existing(session: Session, client_id: str) -> ScanDoc | None:
    return session.scalar(select(ScanDoc).where(ScanDoc.client_id == client_id))


@router.post("/scans", response_model=ScanOut)
async def upload_scan(client_id: str = Form(..., max_length=64), folder: str = Form(...),
                      title: str = Form(...), pages: int = Form(1),
                      pdf: UploadFile = File(...), thumb: UploadFile | None = File(None),
                      session: Session = Depends(get_session), settings: Settings = Depends(get_app_settings)):
    folder_row = resolve_folder(session, folder)
    existing = _existing(session, client_id)
    if existing is not None:
        return _out(existing)  # a retry after a lost response
    body = await _read(pdf, MAX_BYTES)
    if not body.startswith(b"%PDF"):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Bukan file PDF")
    thumb_body = await _read(thumb, 2 * 1024 * 1024) if thumb is not None else None
    doc = ScanDoc(client_id=client_id, folder=folder_row.path, folder_id=folder_row.id,
                  title=title.strip()[:200] or "Scan", pages=max(pages, 1), size_bytes=len(body))
    session.add(doc)
    try:
        session.flush()
    except IntegrityError:  # the same scan arrived on a parallel request first
        session.rollback()
        again = _existing(session, client_id)
        if again is None:
            raise
        return _out(again)
    d = _dir(settings)
    try:
        _write(d / f"{doc.id}.pdf", body)
        if thumb_body:
            _write(d / f"{doc.id}.jpg", thumb_body)
    except OSError:
        session.rollback()
        raise
    session.commit()
    return _out(doc)


@router.get("/scans", response_model=list[ScanOut])
def list_scans(folder: str | None = None, session: Session = Depends(get_session)):
    q = select(ScanDoc).order_by(ScanDoc.created_at.desc(), ScanDoc.id.desc())
    if folder is not None:
        folder_row = resolve_folder(session, folder)
        q = q.where(ScanDoc.folder == folder_row.path)
    return [_out(d) for d in session.scalars(q)]


@router.get("/scans/summary")
def scan_summary(session: Session = Depends(get_session)):
    counts = dict.fromkeys(FOLDERS, 0)
    for f, n in session.execute(select(ScanDoc.folder, func.count()).group_by(ScanDoc.folder)):
        counts[f] = n
    latest = session.scalar(select(ScanDoc).order_by(ScanDoc.created_at.desc(), ScanDoc.id.desc()).limit(1))
    return {"counts": counts, "latest": _out(latest) if latest else None}


def _get(session: Session, scan_id: int) -> ScanDoc:
    d = session.get(ScanDoc, scan_id)
    if d is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Scan tidak ditemukan")
    return d


def _file(settings: Settings, name: str, media: str) -> FileResponse:
    path = Path(settings.scan_dir) / name
    if not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "File scan tidak ada")
    return FileResponse(path, media_type=media)


@router.get("/scans/{scan_id}/pdf")
def scan_pdf(scan_id: int, session: Session = Depends(get_session), settings: Settings = Depends(get_app_settings)):
    return _file(settings, f"{_get(session, scan_id).id}.pdf", "application/pdf")


@router.get("/scans/{scan_id}/thumb")
def scan_thumb(scan_id: int, session: Session = Depends(get_session), settings: Settings = Depends(get_app_settings)):
    return _file(settings, f"{_get(session, scan_id).id}.jpg", "image/jpeg")


@router.patch("/scans/{scan_id}", response_model=ScanOut)
def patch_scan(scan_id: int, body: ScanPatch, session: Session = Depends(get_session)):
    d = _get(session, scan_id)
    if body.folder is not None:
        folder_row = resolve_folder(session, body.folder)
        d.folder = folder_row.path
        d.folder_id = folder_row.id
    if body.title is not None and body.title.strip():
        d.title = body.title.strip()[:200]
    session.commit()
    return _out(d)


@router.post("/scans/{scan_id}/pages", response_model=ScanOut)
async def append_scan_pages(
    scan_id: int,
    pdf: UploadFile = File(...),
    session: Session = Depends(get_session),
    settings: Settings = Depends(get_app_settings),
):
    d = _get(session, scan_id)
    path = Path(settings.scan_dir) / f"{d.id}.pdf"
    if not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "File scan tidak ada")

    incoming = await _read(pdf, MAX_BYTES)
    if not incoming.startswith(b"%PDF"):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Bukan file PDF")

    existing = path.read_bytes()
    try:
        merged, total_pages = merge_pdfs(existing, incoming)
    except ValueError:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "PDF tidak valid") from None

    if len(merged) > MAX_BYTES:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "File terlalu besar (maks 50 MB)")

    _write(path, merged)
    d.pages = max(1, total_pages)
    d.size_bytes = len(merged)
    session.commit()
    return _out(d)


@router.delete("/scans/{scan_id}", status_code=204)
def delete_scan(scan_id: int, session: Session = Depends(get_session), settings: Settings = Depends(get_app_settings)):
    d = _get(session, scan_id)
    for ext in ("pdf", "jpg"):
        (Path(settings.scan_dir) / f"{d.id}.{ext}").unlink(missing_ok=True)
    session.delete(d)
    session.commit()
    return Response(status_code=204)
