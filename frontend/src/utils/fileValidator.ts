/**
 * 文件校验工具
 *
 * 校验上传文件的格式和大小：
 * - 仅支持 TXT/MD/DOCX/JPG/JPEG/PNG/BMP/WEBP
 * - 自动排除 GIF
 * - 图片大小限制 5MB
 */

const ALLOWED_DOC_EXTENSIONS = ['txt', 'md', 'docx']
const ALLOWED_IMAGE_EXTENSIONS = ['jpg', 'jpeg', 'png', 'bmp', 'webp']
const ALL_ALLOWED_EXTENSIONS = [...ALLOWED_DOC_EXTENSIONS, ...ALLOWED_IMAGE_EXTENSIONS]
const MAX_IMAGE_SIZE_BYTES = 5 * 1024 * 1024 // 5MB

/**
 * 获取文件扩展名
 */
function getFileExtension(fileName: string): string {
  const lastDot = fileName.lastIndexOf('.')
  if (lastDot < 0) return ''
  return fileName.substring(lastDot + 1).toLowerCase()
}

/**
 * 校验上传文件
 * @param file 待校验文件
 * @returns 错误信息，null 表示校验通过
 */
export function validateFile(file: File): string | null {
  const extension = getFileExtension(file.name)

  // 检查是否为 GIF（自动排除）
  if (extension === 'gif') {
    return '不支持 GIF 格式'
  }

  // 检查扩展名
  if (!ALL_ALLOWED_EXTENSIONS.includes(extension)) {
    return `不支持的文件格式: .${extension}（支持: ${ALL_ALLOWED_EXTENSIONS.join(', ')}）`
  }

  // 图片大小检查
  if (ALLOWED_IMAGE_EXTENSIONS.includes(extension)) {
    if (file.size > MAX_IMAGE_SIZE_BYTES) {
      const sizeMB = (file.size / (1024 * 1024)).toFixed(1)
      return `图片大小超过限制: ${sizeMB}MB（最大 5MB）`
    }
  }

  return null
}

/**
 * 判断文件是否为图片
 */
export function isImageFile(fileName: string): boolean {
  const extension = getFileExtension(fileName)
  return ALLOWED_IMAGE_EXTENSIONS.includes(extension)
}

/**
 * 判断文件是否为文档
 */
export function isDocFile(fileName: string): boolean {
  const extension = getFileExtension(fileName)
  return ALLOWED_DOC_EXTENSIONS.includes(extension)
}
