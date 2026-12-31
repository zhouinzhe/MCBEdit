package com.bedrockeditor.root;

interface IWorldBridgeService {
    /**
     * Returns JSON diagnostics for SukiSU Nova / KernelSU / Magisk / APatch:
     * uid, selinuxMode, selinuxContext, rootImpl, mountNamespaceGlobal, capabilities, etc.
     */
    String inspectEnvironment(in String[] targetPackages);

    /**
     * Scans whitelisted Minecraft Bedrock world folders and returns JSON array of RootWorldMeta.
     */
    String listMinecraftWorlds(in String[] targetPackages, int userId);

    /**
     * Checks whether any of the target Minecraft packages is currently running (via /proc scan).
     */
    boolean isMinecraftRunning(in String[] targetPackages);

    /**
     * Securely pulls a whitelisted game world directory into the app's private sandbox directory.
     * Returns JSON metadata capturing original uid/gid/mode/SELinux context for lossless restore.
     */
    String pullWorldToSandbox(String sourceWorldDir, String destSandboxDir, String allowedAppSandboxRoot);

    /**
     * Atomically pushes a modified world from the app's sandbox back into the whitelisted game path:
     * stages into a sibling temp dir, restores uid/gid/mode/SELinux context, and performs atomic swap.
     * Returns "OK" or throws IllegalStateException / SecurityException.
     */
    String pushWorldFromSandbox(
        String sourceSandboxDir,
        String targetWorldDir,
        String allowedAppSandboxRoot,
        String originalMetadataJson
    );

    /**
     * Resolves public base/split APK file paths for whitelisted Minecraft packages (via argv `pm path`),
     * enabling the unprivileged App process to read game textures without running zip parsing in uid=0.
     */
    String resolvePackageApkPaths(in String[] targetPackages);
}
