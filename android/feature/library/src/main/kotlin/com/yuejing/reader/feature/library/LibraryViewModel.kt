package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.userMessage
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookImportRepository
import com.yuejing.reader.core.data.DownloadProgress
import com.yuejing.reader.core.data.ImportResult
import com.yuejing.reader.core.data.RemoteBookRef
import com.yuejing.reader.core.data.RemoteLibraryRepository
import com.yuejing.reader.core.model.RemoteLibrary
import com.yuejing.reader.core.model.RemoteProtocol
import com.yuejing.reader.core.remote.CertificateInfo
import com.yuejing.reader.core.remote.DavEntry
import com.yuejing.reader.core.remote.OpdsEntry
import com.yuejing.reader.core.remote.OpdsFeed
import com.yuejing.reader.core.remote.OpdsSearch
import com.yuejing.reader.core.remote.RemoteException
import com.yuejing.reader.core.remote.isSupportedBook
import com.yuejing.reader.core.remote.preferredAcquisition
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.net.URI
import javax.inject.Inject

internal sealed interface LibraryPage {
    data object Home : LibraryPage
    data object Telegram : LibraryPage
    data class EditRemote(val libraryId: String?) : LibraryPage
    data class BrowseWebDav(val libraryId: String) : LibraryPage
    data class BrowseOpds(val libraryId: String) : LibraryPage
    data object BookSources : LibraryPage
    data object SourceSubscriptions : LibraryPage
    data class DebugSource(val sourceId: String, val sourceName: String) : LibraryPage
}

internal data class CertificatePrompt(
    val certificate: CertificateInfo,
    val isChanged: Boolean,
)

internal sealed interface RemoteBookDownloadState {
    data object Idle : RemoteBookDownloadState
    data class Downloading(val bytes: Long, val totalBytes: Long?) : RemoteBookDownloadState
    data object Imported : RemoteBookDownloadState
    data object AlreadyOnShelf : RemoteBookDownloadState
    data class Failed(val reason: String) : RemoteBookDownloadState
}

internal data class RemoteFormState(
    val editingId: String? = null,
    val protocol: RemoteProtocol = RemoteProtocol.WEBDAV,
    val baseUrl: String = "",
    val name: String = "",
    val username: String = "",
    val password: String = "",
    val hasExistingPassword: Boolean = false,
    val existingTrustedCertSha256: String? = null,
    val urlError: String? = null,
    val passwordError: String? = null,
    val generalError: String? = null,
    val isTesting: Boolean = false,
    val certPrompt: CertificatePrompt? = null,
)

internal data class WebDavBrowseState(
    val library: RemoteLibrary? = null,
    val pathStack: List<String> = emptyList(),
    val entries: List<DavEntry> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val certPrompt: CertificatePrompt? = null,
    val bookStates: Map<String, RemoteBookDownloadState> = emptyMap(),
    val batchProgress: DownloadProgress? = null,
) {
    val currentUrl: String? get() = pathStack.lastOrNull()
}

internal data class OpdsFeedLayer(
    val title: String,
    val url: String?,
    val search: OpdsSearch?,
    val searchQuery: String?,
    val entries: List<OpdsEntry>,
    val nextUrl: String?,
)

internal data class OpdsBrowseState(
    val library: RemoteLibrary? = null,
    val feedStack: List<OpdsFeedLayer> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val certPrompt: CertificatePrompt? = null,
    val searchInput: String = "",
    val bookStates: Map<String, RemoteBookDownloadState> = emptyMap(),
) {
    val currentLayer: OpdsFeedLayer? get() = feedStack.lastOrNull()
}

internal data class LibraryUiState(
    val isImporting: Boolean = false,
    val lastResult: ImportResult? = null,
    /** Result still waiting to be announced in a Snackbar; cleared once shown. */
    val pendingSnackbar: ImportResult? = null,
    val remoteLibraries: List<RemoteLibrary> = emptyList(),
    val currentPage: LibraryPage = LibraryPage.Home,
    val formState: RemoteFormState = RemoteFormState(),
    val webDavState: WebDavBrowseState = WebDavBrowseState(),
    val opdsState: OpdsBrowseState = OpdsBrowseState(),
)

@HiltViewModel
internal class LibraryViewModel @Inject constructor(
    private val bookImportRepository: BookImportRepository,
    private val remoteLibraryRepository: RemoteLibraryRepository,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private var browseJob: Job? = null
    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            remoteLibraryRepository.observeAll().collect { list ->
                _uiState.update { it.copy(remoteLibraries = list) }
            }
        }
    }

    // ---- 本地导入（保持原有行为不变） ----

    fun importBooks(uris: List<Uri>) {
        if (uris.isEmpty() || _uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            try {
                val result = bookImportRepository.import(uris)
                _uiState.update { it.copy(lastResult = result, pendingSnackbar = result) }
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    fun onSnackbarShown() {
        _uiState.update { it.copy(pendingSnackbar = null) }
    }

    // ---- 子页导航 ----

    fun openAddRemote() {
        cancelRemoteJobs()
        _uiState.update {
            it.copy(
                currentPage = LibraryPage.EditRemote(null),
                formState = RemoteFormState(),
            )
        }
    }

    fun openEditRemote(library: RemoteLibrary) {
        cancelRemoteJobs()
        _uiState.update {
            it.copy(
                currentPage = LibraryPage.EditRemote(library.id),
                formState = RemoteFormState(
                    editingId = library.id,
                    protocol = library.protocol,
                    baseUrl = library.baseUrl,
                    name = library.name,
                    username = library.username.orEmpty(),
                    password = "",
                    hasExistingPassword = library.hasPassword,
                    existingTrustedCertSha256 = library.trustedCertSha256,
                ),
            )
        }
    }

    fun deleteRemoteLibrary(id: String) {
        viewModelScope.launch {
            remoteLibraryRepository.delete(id)
        }
    }

    fun openRemoteLibrary(library: RemoteLibrary) {
        cancelRemoteJobs()
        when (library.protocol) {
            RemoteProtocol.WEBDAV -> {
                _uiState.update {
                    it.copy(
                        currentPage = LibraryPage.BrowseWebDav(library.id),
                        webDavState = WebDavBrowseState(
                            library = library,
                            pathStack = listOf(library.baseUrl),
                            isLoading = true,
                        ),
                    )
                }
                loadWebDavDirectory(library.id, library.baseUrl)
            }

            RemoteProtocol.OPDS -> {
                _uiState.update {
                    it.copy(
                        currentPage = LibraryPage.BrowseOpds(library.id),
                        opdsState = OpdsBrowseState(
                            library = library,
                            isLoading = true,
                        ),
                    )
                }
                loadOpdsFeed(library.id, url = null, pushToStack = true)
            }
        }
    }

    fun openTelegram() {
        cancelRemoteJobs()
        _uiState.update { it.copy(currentPage = LibraryPage.Telegram) }
    }

    fun openBookSources() {
        cancelRemoteJobs()
        _uiState.update { it.copy(currentPage = LibraryPage.BookSources) }
    }

    fun openSourceSubscriptions() {
        _uiState.update { it.copy(currentPage = LibraryPage.SourceSubscriptions) }
    }

    fun openDebugSource(sourceId: String, sourceName: String) {
        _uiState.update {
            it.copy(currentPage = LibraryPage.DebugSource(sourceId, sourceName))
        }
    }

    fun navigateBack(): Boolean {
        return when (val page = _uiState.value.currentPage) {
            LibraryPage.Home -> false

            LibraryPage.Telegram, LibraryPage.BookSources -> {
                _uiState.update { it.copy(currentPage = LibraryPage.Home) }
                true
            }

            LibraryPage.SourceSubscriptions -> {
                _uiState.update { it.copy(currentPage = LibraryPage.BookSources) }
                true
            }

            is LibraryPage.DebugSource -> {
                _uiState.update { it.copy(currentPage = LibraryPage.BookSources) }
                true
            }

            is LibraryPage.EditRemote -> {
                _uiState.update { it.copy(currentPage = LibraryPage.Home) }
                true
            }

            is LibraryPage.BrowseWebDav -> {
                val stack = _uiState.value.webDavState.pathStack
                if (stack.size > 1) {
                    cancelRemoteJobs()
                    val parentStack = stack.dropLast(1)
                    _uiState.update {
                        it.copy(
                            webDavState = it.webDavState.copy(
                                pathStack = parentStack,
                                isLoading = true,
                                errorMessage = null,
                                certPrompt = null,
                                batchProgress = null,
                            ),
                        )
                    }
                    loadWebDavDirectory(page.libraryId, parentStack.last())
                } else {
                    leaveBrowsePage()
                }
                true
            }

            is LibraryPage.BrowseOpds -> {
                val stack = _uiState.value.opdsState.feedStack
                if (stack.size > 1) {
                    cancelRemoteJobs()
                    val popped = stack.dropLast(1)
                    _uiState.update {
                        it.copy(
                            opdsState = it.opdsState.copy(
                                feedStack = popped,
                                isLoading = false,
                                isLoadingMore = false,
                                errorMessage = null,
                                certPrompt = null,
                            ),
                        )
                    }
                } else {
                    leaveBrowsePage()
                }
                true
            }
        }
    }

    fun leaveBrowsePage() {
        cancelRemoteJobs()
        _uiState.update {
            it.copy(
                currentPage = LibraryPage.Home,
                webDavState = WebDavBrowseState(),
                opdsState = OpdsBrowseState(),
            )
        }
    }

    private fun cancelRemoteJobs() {
        browseJob?.cancel()
        browseJob = null
        downloadJob?.cancel()
        downloadJob = null
    }

    // ---- 添加 / 编辑远程书库表单 ----

    fun updateFormProtocol(protocol: RemoteProtocol) {
        _uiState.update {
            it.copy(formState = it.formState.copy(protocol = protocol, generalError = null))
        }
    }

    fun updateFormUrl(url: String) {
        val trimmed = url.trim()
        val urlErr = if (trimmed.isNotEmpty() && !trimmed.startsWith("https://", ignoreCase = true)) {
            appContext.getString(R.string.library_form_url_https_only)
        } else {
            null
        }
        _uiState.update {
            it.copy(
                formState = it.formState.copy(
                    baseUrl = url,
                    urlError = urlErr,
                    generalError = null,
                ),
            )
        }
    }

    fun updateFormName(name: String) {
        _uiState.update { it.copy(formState = it.formState.copy(name = name)) }
    }

    fun updateFormUsername(username: String) {
        _uiState.update {
            it.copy(formState = it.formState.copy(username = username, passwordError = null))
        }
    }

    fun updateFormPassword(password: String) {
        _uiState.update {
            it.copy(formState = it.formState.copy(password = password, passwordError = null))
        }
    }

    fun dismissFormCertPrompt() {
        _uiState.update { it.copy(formState = it.formState.copy(certPrompt = null)) }
    }

    fun trustFormCertificateAndRetry() {
        val cert = _uiState.value.formState.certPrompt?.certificate ?: return
        // Keep the trusted fingerprint in the form so a retry after e.g. a wrong password does not ask again.
        _uiState.update {
            it.copy(formState = it.formState.copy(certPrompt = null, existingTrustedCertSha256 = cert.sha256))
        }
        testAndSaveRemote()
    }

    fun testAndSaveRemote() {
        val form = _uiState.value.formState
        if (form.isTesting) return

        val normalizedUrl = form.baseUrl.trim()
        if (!normalizedUrl.startsWith("https://", ignoreCase = true)) {
            _uiState.update {
                it.copy(
                    formState = form.copy(
                        urlError = appContext.getString(R.string.library_form_url_https_only),
                    ),
                )
            }
            return
        }

        val effectiveUsername = form.username.trim().takeIf { it.isNotEmpty() }
        val effectivePassword: String? = when {
            effectiveUsername == null -> ""
            form.editingId != null && form.password.isEmpty() -> null
            else -> form.password
        }
        val effectiveName = form.name.trim().ifEmpty { extractHost(normalizedUrl) }
        val effectiveTrustedCert = form.existingTrustedCertSha256

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    formState = it.formState.copy(
                        isTesting = true,
                        urlError = null,
                        passwordError = null,
                        generalError = null,
                        certPrompt = null,
                    ),
                )
            }
            try {
                remoteLibraryRepository.testConnection(
                    protocol = form.protocol,
                    baseUrl = normalizedUrl,
                    username = effectiveUsername,
                    password = effectivePassword,
                    trustedCertSha256 = effectiveTrustedCert,
                    existingId = form.editingId,
                )
                remoteLibraryRepository.save(
                    id = form.editingId,
                    name = effectiveName,
                    protocol = form.protocol,
                    baseUrl = normalizedUrl,
                    username = effectiveUsername,
                    password = effectivePassword,
                    trustedCertSha256 = effectiveTrustedCert,
                )
                _uiState.update {
                    it.copy(
                        currentPage = LibraryPage.Home,
                        formState = RemoteFormState(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RemoteException.UntrustedCertificate) {
                _uiState.update {
                    it.copy(
                        formState = it.formState.copy(
                            isTesting = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = false),
                        ),
                    )
                }
            } catch (e: RemoteException.CertificateChanged) {
                _uiState.update {
                    it.copy(
                        formState = it.formState.copy(
                            isTesting = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = true),
                        ),
                    )
                }
            } catch (e: RemoteException.Unauthorized) {
                _uiState.update {
                    it.copy(
                        formState = it.formState.copy(
                            isTesting = false,
                            passwordError = e.displayMessage(appContext),
                        ),
                    )
                }
            } catch (e: RemoteException) {
                _uiState.update {
                    it.copy(
                        formState = it.formState.copy(
                            isTesting = false,
                            generalError = e.displayMessage(appContext),
                        ),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        formState = it.formState.copy(
                            isTesting = false,
                            generalError = e.userMessage(appContext),
                        ),
                    )
                }
            }
        }
    }

    // ---- WebDAV 浏览与下载 ----

    fun enterWebDavDirectory(entry: DavEntry) {
        val libId = _uiState.value.webDavState.library?.id ?: return
        if (!entry.isDirectory) return
        cancelRemoteJobs()
        val nextStack = _uiState.value.webDavState.pathStack + entry.url
        _uiState.update {
            it.copy(
                webDavState = it.webDavState.copy(
                    pathStack = nextStack,
                    isLoading = true,
                    errorMessage = null,
                    certPrompt = null,
                    batchProgress = null,
                ),
            )
        }
        loadWebDavDirectory(libId, entry.url)
    }

    fun retryWebDav() {
        val state = _uiState.value.webDavState
        val libId = state.library?.id ?: return
        val url = state.currentUrl ?: return
        loadWebDavDirectory(libId, url)
    }

    fun dismissWebDavCertPrompt() {
        _uiState.update { it.copy(webDavState = it.webDavState.copy(certPrompt = null)) }
    }

    fun trustWebDavCertAndRetry() {
        val state = _uiState.value.webDavState
        val libId = state.library?.id ?: return
        val cert = state.certPrompt?.certificate ?: return
        val url = state.currentUrl ?: return
        _uiState.update { it.copy(webDavState = it.webDavState.copy(certPrompt = null, isLoading = true)) }
        viewModelScope.launch {
            remoteLibraryRepository.trustCertificate(libId, cert.sha256)
            loadWebDavDirectory(libId, url)
        }
    }

    private fun loadWebDavDirectory(libraryId: String, directoryUrl: String) {
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            _uiState.update {
                it.copy(webDavState = it.webDavState.copy(isLoading = true, errorMessage = null))
            }
            try {
                val rawEntries = remoteLibraryRepository.listWebDav(libraryId, directoryUrl)
                val filtered = rawEntries.filter { it.isDirectory || it.isSupportedBook() }
                _uiState.update {
                    it.copy(
                        webDavState = it.webDavState.copy(
                            entries = filtered,
                            isLoading = false,
                            errorMessage = null,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RemoteException.UntrustedCertificate) {
                _uiState.update {
                    it.copy(
                        webDavState = it.webDavState.copy(
                            isLoading = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = false),
                        ),
                    )
                }
            } catch (e: RemoteException.CertificateChanged) {
                _uiState.update {
                    it.copy(
                        webDavState = it.webDavState.copy(
                            isLoading = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = true),
                        ),
                    )
                }
            } catch (e: RemoteException) {
                _uiState.update {
                    it.copy(
                        webDavState = it.webDavState.copy(
                            isLoading = false,
                            errorMessage = e.displayMessage(appContext),
                        ),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        webDavState = it.webDavState.copy(
                            isLoading = false,
                            errorMessage = e.userMessage(appContext),
                        ),
                    )
                }
            }
        }
    }

    fun downloadWebDavBook(entry: DavEntry) {
        val libId = _uiState.value.webDavState.library?.id ?: return
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            setWebDavBookState(entry.url, RemoteBookDownloadState.Downloading(0L, entry.size))
            try {
                val result = remoteLibraryRepository.downloadAndImport(
                    id = libId,
                    books = listOf(RemoteBookRef(entry.url, entry.name)),
                    onProgress = { p ->
                        setWebDavBookState(entry.url, RemoteBookDownloadState.Downloading(p.bytes, p.totalBytes))
                    },
                )
                val nextState = when {
                    result.failures.isNotEmpty() -> RemoteBookDownloadState.Failed(result.failures.first().reason)
                    result.reused > 0 -> RemoteBookDownloadState.AlreadyOnShelf
                    else -> RemoteBookDownloadState.Imported
                }
                setWebDavBookState(entry.url, nextState)
                _uiState.update { it.copy(pendingSnackbar = result) }
            } catch (e: CancellationException) {
                setWebDavBookState(entry.url, RemoteBookDownloadState.Idle)
                throw e
            }
        }
    }

    fun importCurrentWebDavFolder() {
        val state = _uiState.value.webDavState
        val libId = state.library?.id ?: return
        if (downloadJob?.isActive == true) return
        val pendingBooks = state.entries.filter { entry ->
            !entry.isDirectory && entry.isSupportedBook() &&
                state.bookStates[entry.url] !is RemoteBookDownloadState.Imported &&
                state.bookStates[entry.url] !is RemoteBookDownloadState.AlreadyOnShelf
        }
        if (pendingBooks.isEmpty()) return

        downloadJob = viewModelScope.launch {
            var totalImported = 0
            var totalReused = 0
            val allFailures = mutableListOf<com.yuejing.reader.core.data.ImportFailure>()
            val allReusedTitles = mutableListOf<String>()

            try {
                pendingBooks.forEachIndexed { idx, entry ->
                    setWebDavBookState(entry.url, RemoteBookDownloadState.Downloading(0L, entry.size))
                    val result = remoteLibraryRepository.downloadAndImport(
                        id = libId,
                        books = listOf(RemoteBookRef(entry.url, entry.name)),
                        onProgress = { p ->
                            val batch = DownloadProgress(
                                index = idx + 1,
                                total = pendingBooks.size,
                                fileName = entry.name,
                                bytes = p.bytes,
                                totalBytes = p.totalBytes,
                            )
                            _uiState.update {
                                it.copy(
                                    webDavState = it.webDavState.copy(
                                        batchProgress = batch,
                                        bookStates = it.webDavState.bookStates + (
                                            entry.url to RemoteBookDownloadState.Downloading(p.bytes, p.totalBytes)
                                        ),
                                    ),
                                )
                            }
                        },
                    )
                    totalImported += result.imported
                    totalReused += result.reused
                    allFailures += result.failures
                    allReusedTitles += result.reusedTitles
                    val bookState = when {
                        result.failures.isNotEmpty() -> RemoteBookDownloadState.Failed(result.failures.first().reason)
                        result.reused > 0 -> RemoteBookDownloadState.AlreadyOnShelf
                        else -> RemoteBookDownloadState.Imported
                    }
                    setWebDavBookState(entry.url, bookState)
                }
                val combined = ImportResult(
                    imported = totalImported,
                    reused = totalReused,
                    failures = allFailures,
                    reusedTitles = allReusedTitles,
                )
                _uiState.update {
                    it.copy(
                        pendingSnackbar = combined,
                        webDavState = it.webDavState.copy(batchProgress = null),
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(webDavState = it.webDavState.copy(batchProgress = null)) }
                throw e
            }
        }
    }

    private fun setWebDavBookState(url: String, state: RemoteBookDownloadState) {
        _uiState.update {
            it.copy(
                webDavState = it.webDavState.copy(
                    bookStates = it.webDavState.bookStates + (url to state),
                ),
            )
        }
    }

    // ---- OPDS 浏览、搜索、分页与下载 ----

    suspend fun getOpdsHttpClient(libraryId: String): OkHttpClient =
        remoteLibraryRepository.httpClient(libraryId)

    fun openOpdsNavigation(entry: OpdsEntry) {
        val libId = _uiState.value.opdsState.library?.id ?: return
        val navUrl = entry.navigationUrl ?: return
        loadOpdsFeed(libId, url = navUrl, pushToStack = true)
    }

    fun updateOpdsSearchInput(query: String) {
        _uiState.update { it.copy(opdsState = it.opdsState.copy(searchInput = query)) }
    }

    fun submitOpdsSearch() {
        val state = _uiState.value.opdsState
        val libId = state.library?.id ?: return
        val search = state.currentLayer?.search ?: return
        val query = state.searchInput.trim()
        if (query.isEmpty()) return

        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            _uiState.update {
                it.copy(opdsState = it.opdsState.copy(isLoading = true, errorMessage = null, certPrompt = null))
            }
            try {
                val feed = remoteLibraryRepository.searchOpds(libId, search, query)
                val layer = OpdsFeedLayer(
                    title = feed.title.ifBlank { query },
                    url = null,
                    search = feed.search ?: search,
                    searchQuery = query,
                    entries = feed.entries,
                    nextUrl = feed.nextUrl,
                )
                _uiState.update {
                    it.copy(
                        opdsState = it.opdsState.copy(
                            feedStack = it.opdsState.feedStack + layer,
                            isLoading = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RemoteException.UntrustedCertificate) {
                _uiState.update {
                    it.copy(
                        opdsState = it.opdsState.copy(
                            isLoading = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = false),
                        ),
                    )
                }
            } catch (e: RemoteException.CertificateChanged) {
                _uiState.update {
                    it.copy(
                        opdsState = it.opdsState.copy(
                            isLoading = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = true),
                        ),
                    )
                }
            } catch (e: RemoteException) {
                _uiState.update {
                    it.copy(opdsState = it.opdsState.copy(isLoading = false, errorMessage = e.displayMessage(appContext)))
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(opdsState = it.opdsState.copy(isLoading = false, errorMessage = e.userMessage(appContext)))
                }
            }
        }
    }

    fun loadNextOpdsPage() {
        val state = _uiState.value.opdsState
        val libId = state.library?.id ?: return
        val layer = state.currentLayer ?: return
        val nextUrl = layer.nextUrl ?: return
        if (state.isLoading || state.isLoadingMore) return

        val stackDepth = state.feedStack.size
        browseJob = viewModelScope.launch {
            _uiState.update { it.copy(opdsState = it.opdsState.copy(isLoadingMore = true)) }
            try {
                val nextFeed = remoteLibraryRepository.fetchOpds(libId, nextUrl)
                _uiState.update { ui ->
                    val currentStack = ui.opdsState.feedStack
                    if (currentStack.size != stackDepth) return@update ui
                    val top = currentStack.last()
                    val merged = top.copy(
                        entries = top.entries + nextFeed.entries,
                        nextUrl = nextFeed.nextUrl,
                    )
                    ui.copy(
                        opdsState = ui.opdsState.copy(
                            feedStack = currentStack.dropLast(1) + merged,
                            isLoadingMore = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(opdsState = it.opdsState.copy(isLoadingMore = false)) }
            }
        }
    }

    fun retryOpds() {
        val state = _uiState.value.opdsState
        val libId = state.library?.id ?: return
        val url = state.currentLayer?.url
        loadOpdsFeed(libId, url = url, pushToStack = state.feedStack.isEmpty())
    }

    fun dismissOpdsCertPrompt() {
        _uiState.update { it.copy(opdsState = it.opdsState.copy(certPrompt = null)) }
    }

    fun trustOpdsCertAndRetry() {
        val state = _uiState.value.opdsState
        val libId = state.library?.id ?: return
        val cert = state.certPrompt?.certificate ?: return
        _uiState.update { it.copy(opdsState = it.opdsState.copy(certPrompt = null, isLoading = true)) }
        viewModelScope.launch {
            remoteLibraryRepository.trustCertificate(libId, cert.sha256)
            retryOpds()
        }
    }

    private fun loadOpdsFeed(libraryId: String, url: String?, pushToStack: Boolean) {
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            _uiState.update {
                it.copy(opdsState = it.opdsState.copy(isLoading = true, errorMessage = null, certPrompt = null))
            }
            try {
                val feed = remoteLibraryRepository.fetchOpds(libraryId, url)
                val layer = OpdsFeedLayer(
                    title = feed.title.ifBlank { _uiState.value.opdsState.library?.name.orEmpty() },
                    url = url,
                    search = feed.search,
                    searchQuery = null,
                    entries = feed.entries,
                    nextUrl = feed.nextUrl,
                )
                _uiState.update { ui ->
                    val nextStack = if (pushToStack || ui.opdsState.feedStack.isEmpty()) {
                        ui.opdsState.feedStack + layer
                    } else {
                        ui.opdsState.feedStack.dropLast(1) + layer
                    }
                    ui.copy(
                        opdsState = ui.opdsState.copy(
                            feedStack = nextStack,
                            isLoading = false,
                            errorMessage = null,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RemoteException.UntrustedCertificate) {
                _uiState.update {
                    it.copy(
                        opdsState = it.opdsState.copy(
                            isLoading = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = false),
                        ),
                    )
                }
            } catch (e: RemoteException.CertificateChanged) {
                _uiState.update {
                    it.copy(
                        opdsState = it.opdsState.copy(
                            isLoading = false,
                            certPrompt = CertificatePrompt(e.certificate, isChanged = true),
                        ),
                    )
                }
            } catch (e: RemoteException) {
                _uiState.update {
                    it.copy(opdsState = it.opdsState.copy(isLoading = false, errorMessage = e.displayMessage(appContext)))
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(opdsState = it.opdsState.copy(isLoading = false, errorMessage = e.userMessage(appContext)))
                }
            }
        }
    }

    fun downloadOpdsBook(entry: OpdsEntry) {
        val libId = _uiState.value.opdsState.library?.id ?: return
        val acq = entry.preferredAcquisition() ?: return
        if (downloadJob?.isActive == true) return

        val ext = if (acq.mimeType.lowercase().contains("epub")) "epub" else "txt"
        val safeTitle = entry.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "book" }
        val fileName = "$safeTitle.$ext"

        downloadJob = viewModelScope.launch {
            setOpdsBookState(entry.id, RemoteBookDownloadState.Downloading(0L, null))
            try {
                val result = remoteLibraryRepository.downloadAndImport(
                    id = libId,
                    books = listOf(RemoteBookRef(acq.url, fileName)),
                    onProgress = { p ->
                        setOpdsBookState(entry.id, RemoteBookDownloadState.Downloading(p.bytes, p.totalBytes))
                    },
                )
                val nextState = when {
                    result.failures.isNotEmpty() -> RemoteBookDownloadState.Failed(result.failures.first().reason)
                    result.reused > 0 -> RemoteBookDownloadState.AlreadyOnShelf
                    else -> RemoteBookDownloadState.Imported
                }
                setOpdsBookState(entry.id, nextState)
                _uiState.update { it.copy(pendingSnackbar = result) }
            } catch (e: CancellationException) {
                setOpdsBookState(entry.id, RemoteBookDownloadState.Idle)
                throw e
            }
        }
    }

    private fun setOpdsBookState(entryId: String, state: RemoteBookDownloadState) {
        _uiState.update {
            it.copy(
                opdsState = it.opdsState.copy(
                    bookStates = it.opdsState.bookStates + (entryId to state),
                ),
            )
        }
    }

    companion object {
        internal fun extractHost(url: String): String = runCatching {
            URI(url).host?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: url.removePrefix("https://").substringBefore('/').substringBefore(':')
    }
}


// RemoteException 的协议与认证提示由应用生成，保留状态码和具体修复建议。
private fun RemoteException.displayMessage(context: Context): String =
    if (this is RemoteException.Network) userMessage(context) else message ?: userMessage(context)
