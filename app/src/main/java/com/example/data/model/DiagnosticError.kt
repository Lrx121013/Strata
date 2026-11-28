package com.example.data.model

sealed class DiagnosticError(
    val code: String,
    val messageEn: String,
    val messageZh: String
) {
    class DnsFailure(detail: String = "") : DiagnosticError(
        "DNS_FAILURE",
        "DNS resolution failed. Check hostname or LAN address. $detail".trim(),
        "DNS 解析失败，请检查面板域名或局域网地址。$detail".trim()
    )

    class Timeout(detail: String = "") : DiagnosticError(
        "TIMEOUT",
        "Connection timed out. Check firewall, port, or VPN. $detail".trim(),
        "连接超时，请检查防火墙、端口映射或 VPN 状态。$detail".trim()
    )

    class TlsCertError(
        detail: String = "",
        val peerSha256: String? = null
    ) : DiagnosticError(
        "TLS_CERT_ERROR",
        "TLS certificate verification failed. Import CA or use Trust Once. $detail".trim(),
        "TLS 证书校验失败，可导入自定义 CA 或选择仅本次会话信任。$detail".trim()
    )

    class PinMismatchError(
        val actualSha256: String? = null
    ) : DiagnosticError(
        "PIN_MISMATCH",
        "Certificate pinning mismatch! Server certificate fingerprint changed. Verify before updating or disabling Pinning.",
        "证书固定校验失败！服务器证书指纹已变更，存在中间人风险，请核实后再关闭或更新 Pinning。"
    )

    class Unauthorized401 : DiagnosticError(
        "HTTP_401",
        "Authentication failed (401). Check your API Key or credentials.",
        "鉴权失败 (401)，请检查 API Key 或账号密码是否正确。"
    )

    class Forbidden403(detail: String = "") : DiagnosticError(
        "HTTP_403",
        "Permission denied (403). Your account lacks privileges for this action. $detail".trim(),
        "权限不足 (403)，当前账号无权执行此操作。$detail".trim()
    )

    class NotFound404(detail: String = "") : DiagnosticError(
        "HTTP_404",
        "Endpoint not found (404). Verify panel reverse-proxy subpath or panel version. $detail".trim(),
        "接口未找到 (404)，请检查反向代理子路径或面板版本兼容性。$detail".trim()
    )

    class ProxyError(status: Int) : DiagnosticError(
        "PROXY_$status",
        "Reverse proxy/gateway error ($status). Upstream panel may be down.",
        "反代网关错误 ($status)，上游面板可能未启动或转发异常。"
    )

    class StreamChannelFailed(detail: String = "") : DiagnosticError(
        "STREAM_CHANNEL_FAILED",
        "Failed to negotiate terminal stream_channel. $detail".trim(),
        "终端 stream_channel 凭证交换失败。$detail".trim()
    )

    class DaemonUnreachable(detail: String = "") : DiagnosticError(
        "DAEMON_UNREACHABLE",
        "Remote Daemon node is unreachable over WebSocket. $detail".trim(),
        "Daemon 节点 WebSocket 不可达，请检查节点端口或反代 WebSocket 配置。$detail".trim()
    )

    class SocketIoIncompatible(detail: String = "") : DiagnosticError(
        "SOCKETIO_INCOMPATIBLE",
        "Daemon Socket.IO protocol incompatible. Switching to non-realtime fallback mode. $detail".trim(),
        "Daemon Socket.IO 协议版本不兼容，已切换为非实时轮询降级模式。$detail".trim()
    )

    class UnsupportedVersion(feature: String) : DiagnosticError(
        "UNSUPPORTED_VERSION",
        "Current panel/daemon version does not support: $feature",
        "当前面板或节点版本不支持此功能：$feature"
    )

    class NetworkUnavailable : DiagnosticError(
        "NETWORK_UNAVAILABLE",
        "No active network connection. Showing cached data if available.",
        "当前无可用网络连接，可查看本地离线缓存。"
    )

    class ApiFailure(status: Int, detail: String) : DiagnosticError(
        "API_$status",
        detail.ifBlank { "Panel returned error ($status)." },
        detail.ifBlank { "面板返回错误 ($status)。" }
    )

    fun localized(isZh: Boolean): String = if (isZh) messageZh else messageEn
}
