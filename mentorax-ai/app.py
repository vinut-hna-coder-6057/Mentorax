"""Optional local ranker. Keep this service on a private network."""
import logging
import os
from contextlib import asynccontextmanager
from typing import List

import hmac
from fastapi import FastAPI, Header, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field, field_validator
from semantic_ranker import SemanticEmbeddingError, SentenceEmbeddingRanker
from experience_analysis import router as experience_analysis_router
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.metrics.pairwise import cosine_similarity

MAX_REQUEST_BYTES = 8 * 1024 * 1024

log = logging.getLogger(__name__)
semantic_ranker = SentenceEmbeddingRanker(
    model_name=os.getenv("MENTOR_EMBEDDING_MODEL", "sentence-transformers/all-MiniLM-L6-v2"))


def configured_strategy() -> str:
    return os.getenv("MENTOR_RANKING_STRATEGY", "tfidf").strip().lower()


def api_docs_enabled() -> bool:
    """Keep schemas private by default and never expose them in production."""
    return (os.getenv("MENTOR_API_DOCS_ENABLED", "false").strip().lower() == "true"
            and os.getenv("MENTOR_ENVIRONMENT", "production").strip().lower() not in {
                "prod", "production"})


@asynccontextmanager
async def lifespan(_application):
    if configured_strategy() in {"semantic", "hybrid"}:
        semantic_ranker.start_model_initialization()
    yield


_docs_enabled = api_docs_enabled()
app = FastAPI(title="Mentorax local ranking service",
              docs_url="/docs" if _docs_enabled else None,
              redoc_url="/redoc" if _docs_enabled else None,
              openapi_url="/openapi.json" if _docs_enabled else None,
              lifespan=lifespan)


class Candidate(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: int
    name: str = Field(default="", max_length=255)
    jobTitle: str | None = Field(default=None, max_length=255)
    company: str | None = Field(default=None, max_length=255)
    bio: str | None = Field(default=None, max_length=1000)
    skills: List[str] = Field(default_factory=list, max_length=50)
    interests: str | None = Field(default=None, max_length=500)

    @field_validator("skills")
    @classmethod
    def skills_are_bounded(cls, skills: List[str]) -> List[str]:
        if any(len(skill) > 255 for skill in skills):
            raise ValueError("skill entries must be at most 255 characters")
        return skills


class RankingRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    goal: str = Field(min_length=1, max_length=500)
    candidates: List[Candidate] = Field(min_length=1, max_length=500)
    strategy: str | None = Field(default=None, pattern="^(tfidf|semantic|hybrid)$")

    @field_validator("goal")
    @classmethod
    def goal_is_not_blank(cls, goal: str) -> str:
        if not goal.strip():
            raise ValueError("goal must contain non-whitespace characters")
        return goal.strip()

    @field_validator("candidates")
    @classmethod
    def candidate_ids_are_unique(cls, candidates: List[Candidate]) -> List[Candidate]:
        ids = [candidate.id for candidate in candidates]
        if len(ids) != len(set(ids)):
            raise ValueError("candidate IDs must be unique")
        return candidates


class RankingBatch(BaseModel):
    model_config = ConfigDict(extra="forbid")

    requests: List[RankingRequest] = Field(min_length=1, max_length=5)


class KnowledgeCandidate(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: int
    text: str = Field(min_length=1, max_length=1200)


class KnowledgeRankingRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    query: str = Field(min_length=1, max_length=500)
    candidates: List[KnowledgeCandidate] = Field(min_length=1, max_length=250)

    @field_validator("query")
    @classmethod
    def query_is_not_blank(cls, query: str) -> str:
        if not query.strip():
            raise ValueError("query must contain non-whitespace characters")
        return query.strip()

    @field_validator("candidates")
    @classmethod
    def candidate_ids_are_unique(cls, candidates: List[KnowledgeCandidate]) -> List[KnowledgeCandidate]:
        ids = [candidate.id for candidate in candidates]
        if len(ids) != len(set(ids)):
            raise ValueError("candidate IDs must be unique")
        return candidates


class RequestBodyLimitMiddleware:
    """Enforce the body limit for both declared and streamed request bodies."""

    def __init__(self, application):
        self.application = application

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            await self.application(scope, receive, send)
            return

        content_length = next((value for key, value in scope.get("headers", [])
                               if key.lower() == b"content-length"), None)
        if content_length is not None:
            try:
                if int(content_length) > MAX_REQUEST_BYTES:
                    await self._reject(send, 413, "Request body too large")
                    return
            except ValueError:
                await self._reject(send, 400, "Invalid Content-Length")
                return

        body = bytearray()
        while True:
            message = await receive()
            if message["type"] == "http.disconnect":
                return
            body.extend(message.get("body", b""))
            if len(body) > MAX_REQUEST_BYTES:
                await self._reject(send, 413, "Request body too large")
                return
            if not message.get("more_body", False):
                break

        replay_pending = True

        async def replay_receive():
            nonlocal replay_pending
            if replay_pending:
                replay_pending = False
                return {"type": "http.request", "body": bytes(body), "more_body": False}
            return await receive()

        await self.application(scope, replay_receive, send)

    @staticmethod
    async def _reject(send, status_code, detail):
        body = (f'{{"detail":"{detail}"}}').encode("utf-8")
        await send({"type": "http.response.start", "status": status_code,
                    "headers": [(b"content-type", b"application/json"),
                                (b"content-length", str(len(body)).encode("ascii"))]})
        await send({"type": "http.response.body", "body": body})


app.add_middleware(RequestBodyLimitMiddleware)
app.include_router(experience_analysis_router)


@app.exception_handler(RequestValidationError)
async def safe_validation_error(_request: Request, _exception: RequestValidationError):
    # Do not echo profile text or oversized input values in validation responses.
    return JSONResponse(status_code=422, content={"detail": "Invalid ranking request"})


@app.get("/health")
def health():
    """Basic process liveness; optional model readiness is reported separately."""
    return {"status": "ok"}


@app.get("/ready")
def readiness(strategy: str | None = None):
    selected_strategy = (strategy or configured_strategy()).strip().lower()
    if selected_strategy not in {"tfidf", "semantic", "hybrid"}:
        raise HTTPException(status_code=422, detail="Invalid ranking strategy")
    if selected_strategy == "tfidf":
        return {"status": "ready", "strategy": selected_strategy, "semanticModel": "not_required"}

    if semantic_ranker.model_state == "not_loaded":
        semantic_ranker.start_model_initialization()
    model_state = semantic_ranker.model_state
    if model_state == "ready":
        return {"status": "ready", "strategy": selected_strategy, "semanticModel": "ready"}

    public_model_state = "warming" if model_state in {"not_loaded", "loading"} else "unavailable"
    return JSONResponse(status_code=503, content={
        "status": "not_ready", "strategy": selected_strategy, "semanticModel": public_model_state,
    })


def ensure_semantic_model_ready() -> None:
    state = semantic_ranker.model_state
    if state == "not_loaded":
        semantic_ranker.start_model_initialization()
        state = semantic_ranker.model_state
    if state != "ready":
        raise SemanticEmbeddingError("Semantic embedding model is warming up or unavailable")


def profile_text(candidate: Candidate) -> str:
    return " ".join(filter(None, [
        " ".join(candidate.skills), candidate.jobTitle, candidate.company,
        candidate.bio, candidate.interests,
    ])).strip()


def tfidf_scores(request: RankingRequest) -> list[float]:
    documents = [request.goal] + [profile_text(candidate) for candidate in request.candidates]
    try:
        matrix = TfidfVectorizer(ngram_range=(1, 2), stop_words="english").fit_transform(documents)
    except ValueError:
        raise HTTPException(status_code=503, detail="TF-IDF vectorization failed") from None
    return [float(score) for score in cosine_similarity(matrix[0:1], matrix[1:]).flatten()]


def percentile_scores(scores: list[float]) -> list[float]:
    if len(scores) == 1:
        return [1.0]
    ordered = sorted(range(len(scores)), key=lambda index: (-scores[index], index))
    result = [0.0] * len(scores)
    position = 0
    while position < len(ordered):
        end = position + 1
        while end < len(ordered) and scores[ordered[end]] == scores[ordered[position]]:
            end += 1
        percentile = 1.0 - ((position + end - 1) / 2) / (len(scores) - 1)
        for ranked_position in range(position, end):
            result[ordered[ranked_position]] = percentile
        position = end
    return result


def _require_ranking_auth(authorization: str | None) -> None:
    expected = os.getenv("MENTOR_RANKING_API_TOKEN", "").strip()
    supplied = ""
    if authorization:
        parts = authorization.strip().split()
        if len(parts) == 2 and parts[0].lower() == "bearer":
            supplied = parts[1]
    if not expected or not hmac.compare_digest(supplied.encode("utf-8"), expected.encode("utf-8")):
        raise HTTPException(status_code=503, detail="Ranking service unavailable")


def rank_candidates(request: RankingRequest, strategy: str | None = None):
    """Trusted in-process ranker; HTTP callers must use the authenticated route below."""
    selected_strategy = strategy or request.strategy or os.getenv("MENTOR_RANKING_STRATEGY", "tfidf").lower()
    if selected_strategy not in {"tfidf", "semantic", "hybrid"}:
        raise HTTPException(status_code=422, detail="Invalid ranking strategy")

    try:
        semantic_scores = None
        if selected_strategy == "tfidf":
            scores = tfidf_scores(request)
            method = "TF-IDF cosine similarity"
        elif selected_strategy == "semantic":
            ensure_semantic_model_ready()
            semantic_scores = semantic_ranker.rank(
                request.goal, [profile_text(candidate) for candidate in request.candidates])
            scores = semantic_scores
            method = "Sentence embedding cosine similarity"
        else:
            lexical = tfidf_scores(request)
            ensure_semantic_model_ready()
            semantic_scores = semantic_ranker.rank(
                request.goal, [profile_text(candidate) for candidate in request.candidates])
            try:
                lexical_weight = float(os.getenv("MENTOR_HYBRID_TFIDF_WEIGHT", "0.5"))
            except ValueError:
                raise HTTPException(status_code=503, detail="Hybrid ranking configuration is invalid") from None
            if not 0.0 <= lexical_weight <= 1.0:
                raise HTTPException(status_code=503, detail="Hybrid ranking configuration is invalid")
            lexical_percentiles = percentile_scores(lexical)
            semantic_percentiles = percentile_scores(semantic_scores)
            scores = [lexical_weight * left + (1.0 - lexical_weight) * right
                      for left, right in zip(lexical_percentiles, semantic_percentiles)]
            method = "Hybrid rank-percentile fusion"
    except SemanticEmbeddingError as error:
        log.warning("Semantic ranking unavailable (%s)", type(error).__name__)
        raise HTTPException(status_code=503, detail="Semantic ranking unavailable") from None

    ranked = sorted(zip(request.candidates, scores), key=lambda pair: (-float(pair[1]), pair[0].id))
    result = {
        "rankedIds": [candidate.id for candidate, _ in ranked],
        "scores": {str(candidate.id): float(score) for candidate, score in ranked},
        "rankingMethod": method,
    }
    if semantic_scores is not None:
        result["semanticScores"] = {
            str(candidate.id): float(score)
            for candidate, score in zip(request.candidates, semantic_scores)
        }
    minimum_score = _minimum_recommendation_score(selected_strategy)
    eligible_ids = [
        candidate_id for candidate_id in result["rankedIds"]
        if result["scores"][str(candidate_id)] > minimum_score
    ]
    result["rankedIds"] = eligible_ids
    result["scores"] = {str(candidate_id): result["scores"][str(candidate_id)] for candidate_id in eligible_ids}
    if semantic_scores is not None:
        result["semanticScores"] = {
            str(candidate_id): result["semanticScores"][str(candidate_id)]
            for candidate_id in eligible_ids
        }
    return result


@app.post("/rank")
def rank(request: RankingRequest, strategy: str | None = None,
         authorization: str | None = Header(default=None)):
    """Authenticated HTTP endpoint for the in-process bounded ranker."""
    _require_ranking_auth(authorization)
    return rank_candidates(request, strategy)


@app.post("/knowledge/rank")
def rank_knowledge(request: KnowledgeRankingRequest,
                    authorization: str | None = Header(default=None)):
    """Request-scoped contribution similarity; no contribution embeddings are cached."""
    _require_ranking_auth(authorization)
    try:
        ensure_semantic_model_ready()
        scores = semantic_ranker.rank_uncached(
            request.query, [candidate.text for candidate in request.candidates])
    except SemanticEmbeddingError as error:
        log.warning("Knowledge semantic ranking unavailable (%s)", type(error).__name__)
        raise HTTPException(status_code=503, detail="Semantic ranking unavailable") from None
    return {"scores": {str(candidate.id): score
                       for candidate, score in zip(request.candidates, scores)}}


def _minimum_recommendation_score(strategy: str) -> float:
    variable = "MENTOR_MIN_RECOMMENDATION_SCORE"
    default = "0.0"
    try:
        threshold = float(os.getenv(variable, default))
    except ValueError:
        raise HTTPException(status_code=503, detail="Ranking threshold configuration is invalid") from None
    if not 0.0 <= threshold <= 1.0:
        raise HTTPException(status_code=503, detail="Ranking threshold configuration is invalid")
    return threshold


@app.post("/rank/batch")
def rank_batch(batch: RankingBatch, authorization: str | None = Header(default=None)):
    """Rank up to five independent pages in one bounded HTTP request."""
    _require_ranking_auth(authorization)
    results = []
    for request in batch.requests:
        try:
            results.append({"result": rank(request, authorization=authorization)})
        except HTTPException:
            # Keep failures isolated to their page and avoid returning request data.
            results.append({"available": False})
        except Exception as error:
            # A page-level unexpected failure must not discard successful peers.
            log.warning("Batch ranking page unavailable (%s)", type(error).__name__)
            results.append({"available": False})
    return {"results": results}
