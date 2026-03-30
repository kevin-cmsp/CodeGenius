import axios from 'axios'
import type {
  CreateTaskRequest,
  CreateTaskResponse,
  TaskContext,
  EnvironmentInfo,
  RollbackResponse,
  DiffResponse,
  ResourceStatus,
  WorkflowModesResponse,
  ConfirmResponse
} from '@/types'

const http = axios.create({
  baseURL: '/api',
  timeout: 120000,
  headers: {
    'Content-Type': 'application/json'
  }
})

http.interceptors.response.use(
  (response) => response.data,
  (error) => {
    const message = error.response?.data?.error || error.message || '请求失败'
    if (error.code === 'ECONNABORTED') {
      console.error('请求超时，请检查后端服务是否正常运行')
    } else if (error.response?.status !== 500) {
      console.error('API 请求错误:', message)
    }
    return Promise.reject(new Error(message))
  }
)

export const taskApi = {
  createTask(data: CreateTaskRequest): Promise<CreateTaskResponse> {
    return http.post('/task/create', data)
  },

  getTask(taskId: string): Promise<TaskContext> {
    return http.get(`/task/${taskId}`)
  },

  getEnvironment(): Promise<EnvironmentInfo> {
    return http.get('/task/environment')
  },

  rollbackTask(taskId: string): Promise<RollbackResponse> {
    return http.post(`/task/${taskId}/rollback`)
  },

  getTaskDiff(taskId: string): Promise<DiffResponse> {
    return http.get(`/task/${taskId}/diff`)
  },

  getResourceStatus(): Promise<ResourceStatus> {
    return http.get('/task/system/resources')
  },

  getWorkflowModes(): Promise<WorkflowModesResponse> {
    return http.get('/task/workflow/modes')
  },

  confirmTask(taskId: string, confirmed: boolean): Promise<ConfirmResponse> {
    return http.post(`/task/${taskId}/confirm`, { confirmed })
  }
}

export const uploadApi = {
  uploadFile(file: File): Promise<{ path: string; message: string }> {
    const formData = new FormData()
    formData.append('file', file)
    return http.post('/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 120000
    })
  }
}
