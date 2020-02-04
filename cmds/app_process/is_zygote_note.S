// This file adds the elf note to indicate to the linker that this process is
// the zygote.

.section .note.zygote,"a",%note
.balign 4
