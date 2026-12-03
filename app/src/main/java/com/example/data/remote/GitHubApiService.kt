package com.example.data.remote

import com.example.data.model.CreateBlobRequest
import com.example.data.model.CreateBlobResponse
import com.example.data.model.CreateCommitRequest
import com.example.data.model.CreateCommitResponse
import com.example.data.model.CreateRepoRequest
import com.example.data.model.CreateTreeRequest
import com.example.data.model.CreateTreeResponse
import com.example.data.model.GetContentResponse
import com.example.data.model.GitCommitResponse
import com.example.data.model.GitHubRelease
import com.example.data.model.GitHubRepo
import com.example.data.model.GitHubUser
import com.example.data.model.GitRefResponse
import com.example.data.model.PutFileRequest
import com.example.data.model.PutFileResponse
import com.example.data.model.UpdateRefRequest
import com.example.data.model.WorkflowJobsResponse
import com.example.data.model.WorkflowRunsResponse
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface GitHubApiService {

    @GET("user")
    suspend fun getAuthenticatedUser(): GitHubUser

    @GET("user/repos")
    suspend fun getUserRepos(
        @Query("sort") sort: String = "updated",
        @Query("per_page") perPage: Int = 50,
        @Query("affiliation") affiliation: String = "owner,collaborator"
    ): List<GitHubRepo>

    @POST("user/repos")
    suspend fun createRepo(@Body request: CreateRepoRequest): GitHubRepo

    @GET("repos/{owner}/{repo}")
    suspend fun getRepo(
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): GitHubRepo

    @GET("repos/{owner}/{repo}/contents/{path}")
    suspend fun getFileContent(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("path", encoded = true) path: String,
        @Query("ref") ref: String? = null
    ): Response<GetContentResponse>

    // Raw file body (no base64 envelope). Used by the AI Build Doctor to
    // fetch implicated source files from the builder repo for patching.
    @Headers("Accept: application/vnd.github.raw+json")
    @GET("repos/{owner}/{repo}/contents/{path}")
    suspend fun getFileContentRaw(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("path", encoded = true) path: String,
        @Query("ref") ref: String? = null
    ): Response<ResponseBody>

    @PUT("repos/{owner}/{repo}/contents/{path}")
    suspend fun putFileContent(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("path", encoded = true) path: String,
        @Body request: PutFileRequest
    ): PutFileResponse

    // Git Data API (single atomic commit)
    @GET("repos/{owner}/{repo}/git/ref/heads/{branch}")
    suspend fun getBranchRef(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("branch") branch: String
    ): Response<GitRefResponse>

    @GET("repos/{owner}/{repo}/git/commits/{commitSha}")
    suspend fun getGitCommit(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("commitSha") commitSha: String
    ): GitCommitResponse

    @POST("repos/{owner}/{repo}/git/blobs")
    suspend fun createBlob(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Body request: CreateBlobRequest
    ): CreateBlobResponse

    @POST("repos/{owner}/{repo}/git/trees")
    suspend fun createTree(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Body request: CreateTreeRequest
    ): CreateTreeResponse

    @POST("repos/{owner}/{repo}/git/commits")
    suspend fun createCommit(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Body request: CreateCommitRequest
    ): CreateCommitResponse

    @PATCH("repos/{owner}/{repo}/git/refs/heads/{branch}")
    suspend fun updateBranchRef(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("branch") branch: String,
        @Body request: UpdateRefRequest
    ): GitRefResponse

    @GET("repos/{owner}/{repo}/actions/runs")
    suspend fun getWorkflowRuns(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("per_page") perPage: Int = 25
    ): WorkflowRunsResponse

    @GET("repos/{owner}/{repo}/actions/runs/{runId}/jobs")
    suspend fun getWorkflowJobs(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("runId") runId: Long
    ): WorkflowJobsResponse

    // Plain-text log of one Actions job (GitHub redirects to a signed URL;
    // OkHttp follows it). Used by the AI Build Doctor on failed runs.
    @GET("repos/{owner}/{repo}/actions/jobs/{jobId}/logs")
    suspend fun getWorkflowJobLogs(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("jobId") jobId: Long
    ): Response<ResponseBody>

    @POST("repos/{owner}/{repo}/actions/runs/{runId}/rerun")
    suspend fun rerunWorkflow(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("runId") runId: Long
    ): Response<Unit>

    @POST("repos/{owner}/{repo}/actions/runs/{runId}/cancel")
    suspend fun cancelWorkflow(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("runId") runId: Long
    ): Response<Unit>

    @GET("repos/{owner}/{repo}/releases")
    suspend fun getReleases(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("per_page") perPage: Int = 30
    ): List<GitHubRelease>
}
