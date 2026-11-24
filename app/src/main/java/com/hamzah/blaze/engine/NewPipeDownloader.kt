package com.hamzah.blaze.engine

import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.net.HttpURLConnection
import java.net.URL

class NewPipeDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val connection = URL(request.url()).openConnection() as HttpURLConnection
        connection.requestMethod = request.httpMethod()
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", USER_AGENT)

        request.headers().forEach { (name, values) ->
            values.forEachIndexed { index, value ->
                if (index == 0) connection.setRequestProperty(name, value)
                else connection.addRequestProperty(name, value)
            }
        }

        val data = request.dataToSend()
        if (data != null) {
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(data.size)
            connection.outputStream.use { it.write(data) }
        }

        val code = connection.responseCode
        val body = runCatching {
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        val headers = connection.headerFields
            .filterKeys { it != null }
            .mapValues { it.value.orEmpty() }
        val response = Response(
            code,
            connection.responseMessage.orEmpty(),
            headers,
            body,
            connection.url?.toString()
        )
        connection.disconnect()
        return response
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}
