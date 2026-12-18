package com.lancall.protocol

import org.json.JSONObject

/** Flat JSON messages exchanged on the host's local WebSocket. */
object Wire {
  const val JOIN = "join"
  const val JOINED = "joined"
  const val JOIN_REJECTED = "join-rejected"
  const val CALL_INVITE = "call-invite"
  const val CALL_ACCEPT = "call-accept"
  const val CALL_REJECT = "call-reject"
  const val OFFER = "offer"
  const val ANSWER = "answer"
  const val ICE = "ice"
  const val CALL_END = "call-end"
  const val RESUME = "resume"
  const val RESUME_OK = "resume-ok"
  const val ICE_RESTART = "ice-restart"

  fun encode(type: String, fill: JSONObject.() -> Unit = {}): String {
    return JSONObject()
        .apply {
          put("type", type)
          fill()
        }
        .toString()
  }

  fun parse(raw: String): JSONObject = JSONObject(raw)
}

object EventNames {
  const val SERVER_STARTED = "server-started"
  const val SERVER_STOPPED = "server-stopped"
  const val HOST_FOUND = "host-found"
  const val HOST_LOST = "host-lost"
  const val PEER_JOINED = "peer-joined"
  const val PEER_LEFT = "peer-left"
  const val INCOMING = "incoming-call"
  const val OUTGOING = "outgoing-call"
  const val CALL_ACCEPTED = "call-accepted"
  const val CALL_REJECTED = "call-rejected"
  const val CALL_ENDED = "call-ended"
  const val REMOTE_VIDEO = "remote-video"
  const val LOCAL_VIDEO = "local-video"
  const val MEDIA = "media-updated"
  const val RECONNECTING = "reconnecting"
  const val RECONNECTED = "reconnected"
  const val CONNECTION_FAILED = "connection-failed"
  const val ERROR = "error"
  const val PERMISSION = "permission-required"
  const val LIFECYCLE = "lifecycle"
  const val SNAPSHOT = "snapshot"
  const val CONNECTION = "connection-state"
}
