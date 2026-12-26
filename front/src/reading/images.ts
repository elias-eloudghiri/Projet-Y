import type { StoryBlock } from '@/api/stories'

/** An image shown in full screen (`ImageViewer`). */
export interface ViewedImage {
  src: string
  alt: string
  /** Size in pixels, known from the content: the viewer sizes the image before it loads. */
  width: number
  height: number
}

/**
 * Number of each image of the content, from 1 in reading order, as the API names them
 * (GET /api/rooms/{code}/images/{number}); 0 for the other blocks.
 */
export function imageNumbers(blocks: StoryBlock[]): number[] {
  let count = 0
  return blocks.map((block) => (block.type === 'image' ? ++count : 0))
}

/**
 * Text alternative of an image. The images have no caption (docs/convention-pdf.md, section 5):
 * only their place in the story can be told.
 */
export function imageAlt(number: number, count: number): string {
  return `Illustration ${number} sur ${count}`
}
