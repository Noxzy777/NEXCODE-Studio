# Local AI research candidates — NEXCODE Studio 0.5.0

This note records model candidates discovered while reviewing Hugging Face repositories for a future on-device coding assistant. **No model is bundled, downloaded, or loaded by NEXCODE 0.5.0.** The app currently supports an Ollama/OpenAI-compatible endpoint when a separate local server is running; native GGUF inference is not implemented.

| Candidate | Repository | Example quantization/file size | License metadata | Notes |
|---|---|---:|---|---|
| Qwen2.5-Coder 0.5B Instruct GGUF | [Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF](https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF) | Q4_K_M: 491,400,064 bytes (about 468.7 MiB) | Apache-2.0 tag | Smallest code-focused candidate checked in this research pass; file still requires significant storage and runtime memory. |
| Qwen2.5-Coder 1.5B Instruct GGUF | [Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF](https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF) | Q4_K_M: 1,117,320,768 bytes (about 1.04 GiB) | Apache-2.0 tag | Larger model; not assumed to fit or perform well on any particular phone. |
| SmolLM2 360M Instruct GGUF | [HuggingFaceTB/SmolLM2-360M-Instruct-GGUF](https://huggingface.co/HuggingFaceTB/SmolLM2-360M-Instruct-GGUF) | Q8_0 file listed at 386,404,992 bytes (about 368.5 MiB) | Apache-2.0 tag | General instruction model, not specifically a code model. |

## Integration gates before enabling local inference

1. Choose a maintained `llama.cpp` Android/ARM64 build and validate its license, provenance, ABI and native dependencies.
2. Add a model download manager with user-selected storage, resumable downloads, verified file hashes and deletion/space controls.
3. Run a CPU-only GGUF smoke test first, measuring load time, memory use, thermal behavior, token speed and app lifecycle on the actual target phone.
4. Only then investigate Vulkan/GPU acceleration. A Vulkan device or driver being present does not prove that a specific `llama.cpp` backend is stable or faster.
5. Keep network providers and the current Ollama endpoint as optional alternatives; never silently send local project content to a remote provider.

Repository sizes and metadata are observations from the Hugging Face repository index during the 0.5.0 development pass. They can change; re-check the model card and exact file revision before integrating or downloading weights.
