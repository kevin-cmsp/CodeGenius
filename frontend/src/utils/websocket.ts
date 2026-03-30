import { Client } from '@stomp/stompjs'
import SockJS from 'sockjs-client'
import type { WsMessage } from '@/types'

let stompClient: Client | null = null

/**
 * WebSocket 工具（基于 STOMP + SockJS）
 */
export function useWebSocket() {
  /**
   * 连接 WebSocket 并订阅任务频道
   */
  function connect(taskId: string, onMessage: (msg: WsMessage) => void) {
    if (stompClient?.active) {
      stompClient.deactivate()
    }

    stompClient = new Client({
      webSocketFactory: () => new SockJS('/ws'),
      reconnectDelay: 5000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,

      onConnect: () => {
        console.log('✅ WebSocket 已连接，订阅任务:', taskId)

        stompClient?.subscribe(`/topic/task/${taskId}`, (message) => {
          try {
            const data: WsMessage = JSON.parse(message.body)
            console.log('📨 收到 WebSocket 消息:', data.type, data.content?.substring(0, 50))
            onMessage(data)
          } catch (e) {
            console.error('WebSocket 消息解析失败', e, '原始消息:', message.body)
          }
        })
      },

      onStompError: (frame) => {
        console.error('❌ WebSocket STOMP 错误:', frame.headers['message'])
      },

      onDisconnect: () => {
        console.log('🔌 WebSocket 已断开')
      }
    })

    stompClient.activate()
  }

  /**
   * 断开 WebSocket 连接
   */
  function disconnect() {
    if (stompClient?.active) {
      stompClient.deactivate()
      stompClient = null
    }
  }

  return { connect, disconnect }
}
