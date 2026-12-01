#!/usr/bin/env bash

set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FRONTEND_DIR="$ROOT_DIR/workflow-frontend"
SERVER_PID_FILE="$ROOT_DIR/workflow-server/server.pid"
SCHEMA_WORKER_PID_FILE="$ROOT_DIR/workflow-server/schema-worker.pid"
WEB_PID_FILE="$FRONTEND_DIR/workflow-web/web.pid"
SERVER_LOG="$ROOT_DIR/workflow-server/server.log"
SCHEMA_WORKER_LOG="$ROOT_DIR/workflow-server/schema-worker.log"
WEB_LOG="$FRONTEND_DIR/workflow-web/web.log"
SERVER_JAR="$ROOT_DIR/workflow-server/workflow-app/target/workflow-server-1.0.0.jar"
MIGRATOR_JAR="$ROOT_DIR/workflow-server/workflow-db-migrator/target/workflow-db-migrator-1.0.0-exec.jar"
RUNTIME_DIR="$ROOT_DIR/workflow-server/.runtime"
WEB_EXECUTABLE="$FRONTEND_DIR/node_modules/.bin/vite"
MOBILE_PID_FILE="$FRONTEND_DIR/workflow-mobile/mobile.pid"
MOBILE_LOG="$FRONTEND_DIR/workflow-mobile/mobile.log"
PACKAGE_SERVICES=()
PACKAGE_DIRECTORIES=()
WEB_PROCESS_PATTERN="node_modules/.bin/vite"

action="${1:-start}"
environment_file="${FLOW_ENV_FILE:-$ROOT_DIR/.env}"

usage() {
    cat <<'EOF'
Usage: ./start.sh [start|restart|restart-backend|stop|pause|status]

  start   Build, migrate, and restart the local application (default)
  restart Build and restart backend, PC, mobile and shared package watchers
  restart-backend Restart only the backend using its existing build; no build or migrations
  pause   Alias for stop
  stop    Stop application processes started by this script
  status  Show local process and endpoint status

Environment:
  START_LOCAL_MYSQL=auto|true|false
      auto starts the Compose MySQL service when DB_HOST is localhost.
  FLOW_FRONTEND_MODULES=none|biz-project[,biz-other]
      Overrides workflow-frontend/config/frontend-modules.json for this launch. Restart to change modules.
EOF
}

log() {
    printf '%s\n' "$*"
}

fail() {
    printf 'ERROR: %s\n' "$*" >&2
    exit 1
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || fail "Required command not found: $1"
}

load_environment() {
    if [[ -f "$environment_file" ]]; then
        set -a
        # shellcheck disable=SC1090
        source "$environment_file"
        set +a
    elif [[ "$action" == "start" || "$action" == "restart" || "$action" == "restart-backend" ]]; then
        fail "Missing $environment_file. Copy .env.example and replace every placeholder."
    fi

    if [[ -n "${JAVA_HOME:-}" ]]; then
        export JAVA_HOME
    fi

    export SERVER_PORT="${SERVER_PORT:-8080}"
    export WEB_PORT="${WEB_PORT:-3000}"
    export MOBILE_PORT="${MOBILE_PORT:-3001}"
    # 与两端 Vite 的 base 一样去掉末尾的斜杠，让探测和提示使用实际的应用入口。
    local context_path="${FLOW_WEB_CONTEXT_PATH:-}"
    context_path="${context_path%/}"
    WEB_URL="http://127.0.0.1:${WEB_PORT}${context_path}/"
    MOBILE_URL="http://127.0.0.1:${MOBILE_PORT}${context_path}/m/"
    # 本地入口使用实际端口拼接精确来源；保留原有 Embed 和显式局域网来源。
    local origin host
    CORS_ALLOWED_ORIGINS="${CORS_ALLOWED_ORIGINS:-https://localhost:8443}"
    for host in localhost 127.0.0.1 "${FLOW_DEV_HOST:-}"; do
        [[ -n "$host" ]] || continue
        for origin in "http://${host}:${WEB_PORT}" "http://${host}:${MOBILE_PORT}"; do
            case ",$CORS_ALLOWED_ORIGINS," in
                *",$origin,"*) ;;
                *) CORS_ALLOWED_ORIGINS="${CORS_ALLOWED_ORIGINS:+$CORS_ALLOWED_ORIGINS,}$origin" ;;
            esac
        done
    done
    export CORS_ALLOWED_ORIGINS
    export DB_HOST="${DB_HOST:-localhost}"
    export DB_PORT="${DB_PORT:-3306}"
    export DB_NAME="${DB_NAME:-workflow}"
    export SPRING_DATASOURCE_URL="${SPRING_DATASOURCE_URL:-jdbc:mysql://${DB_HOST}:${DB_PORT}/${DB_NAME}?serverTimezone=UTC&useUnicode=true&characterEncoding=utf-8&connectionCollation=utf8mb4_unicode_ci&nullCatalogMeansCurrent=true}"
    export SCHEMA_DATASOURCE_URL="${SCHEMA_DATASOURCE_URL:-$SPRING_DATASOURCE_URL}"
}

validate_port() {
    local name="$1"
    local value="$2"
    [[ "$value" =~ ^[0-9]+$ ]] || fail "$name must be an integer"
    ((value >= 1 && value <= 65535)) || fail "$name must be between 1 and 65535"
}

validate_start_environment() {
    local name value bootstrap_password normalized_password
    for name in \
        DB_USERNAME DB_PASSWORD \
        SCHEMA_DB_USERNAME SCHEMA_DB_PASSWORD \
        JWT_SECRET \
        WORKFLOW_BOOTSTRAP_ADMIN_PASSWORD; do
        value="${!name:-}"
        [[ -n "$value" ]] || fail "$name is required in .env"
        [[ "$value" != *"replace-with"* ]] || fail "$name still contains a template placeholder"
    done

    [[ "$DB_USERNAME" != "$SCHEMA_DB_USERNAME" ]] \
        || fail "DB_USERNAME and SCHEMA_DB_USERNAME must be different"

    bootstrap_password="$WORKFLOW_BOOTSTRAP_ADMIN_PASSWORD"
    if ((${#bootstrap_password} < 14 || ${#bootstrap_password} > 72)) \
        || [[ ! "$bootstrap_password" =~ [[:lower:]] ]] \
        || [[ ! "$bootstrap_password" =~ [[:upper:]] ]] \
        || [[ ! "$bootstrap_password" =~ [[:digit:]] ]]; then
        fail "WORKFLOW_BOOTSTRAP_ADMIN_PASSWORD must be 14-72 characters and contain uppercase, lowercase, and numeric characters"
    fi
    normalized_password="$(
        printf '%s' "$bootstrap_password" |
            tr '[:upper:]' '[:lower:]'
    )"
    if [[ "$normalized_password" == *admin* \
        || "$normalized_password" == *password* \
        || "$normalized_password" == *replace-with* ]]; then
        fail "WORKFLOW_BOOTSTRAP_ADMIN_PASSWORD contains a forbidden public pattern"
    fi

    validate_port SERVER_PORT "$SERVER_PORT"
    validate_port WEB_PORT "$WEB_PORT"
    validate_port MOBILE_PORT "$MOBILE_PORT"
    [[ "$WEB_PORT" != "$MOBILE_PORT" && "$WEB_PORT" != "$SERVER_PORT" && "$MOBILE_PORT" != "$SERVER_PORT" ]] || fail "WEB_PORT, MOBILE_PORT and SERVER_PORT must be different"
    validate_port DB_PORT "$DB_PORT"
}

validate_toolchain() {
    local java_major node_major
    for command in java mvn node npm curl lsof ps; do
        require_command "$command"
    done

    java_major="$(
        java -version 2>&1 |
            awk -F'"' '/version/ { split($2, parts, "."); print parts[1]; exit }'
    )"
    [[ "$java_major" =~ ^[0-9]+$ ]] || fail "Unable to determine the Java version"
    ((java_major >= 21)) || fail "JDK 21 or newer is required; found Java $java_major"

    node_major="$(node -p 'Number(process.versions.node.split(".")[0])')"
    [[ "$node_major" =~ ^[0-9]+$ ]] || fail "Unable to determine the Node.js version"
    node -e 'const [major, minor] = process.versions.node.split(".").map(Number); process.exit(major > 22 || (major === 22 && minor >= 12) ? 0 : 1)' \
        || fail "Node.js 22.12 or newer is required"
}

pid_command() {
    ps -p "$1" -o command= 2>/dev/null || true
}

pid_working_directory() {
    lsof -a -p "$1" -d cwd -Fn 2>/dev/null |
        sed -n 's/^n//p' |
        head -n 1
}

pid_is_running() {
    local state
    kill -0 "$1" 2>/dev/null || return 1
    state="$(ps -p "$1" -o state= 2>/dev/null | tr -d '[:space:]')"
    [[ -n "$state" && "$state" != Z* ]]
}

pid_matches_service() {
    local pid="$1"
    local expected_pattern="$2"
    local expected_working_directory="${3:-}"
    local command working_directory

    command="$(pid_command "$pid")"
    [[ "$command" == *"$expected_pattern"* ]] || return 1
    if [[ -n "$expected_working_directory" ]]; then
        working_directory="$(pid_working_directory "$pid")"
        [[ "$working_directory" == "$expected_working_directory" ]] || return 1
    fi
}

stop_pid_file() {
    local pid_file="$1"
    local service_name="$2"
    local expected_pattern="$3"
    local expected_working_directory="${4:-}"
    local pid command working_directory

    [[ -f "$pid_file" ]] || return 0
    pid="$(tr -d '[:space:]' <"$pid_file")"
    if [[ ! "$pid" =~ ^[0-9]+$ ]] || ! pid_is_running "$pid"; then
        rm -f "$pid_file"
        return 0
    fi

    command="$(pid_command "$pid")"
    if ! pid_matches_service \
        "$pid" "$expected_pattern" "$expected_working_directory"; then
        working_directory="$(pid_working_directory "$pid")"
        fail "$service_name PID file points to an unrelated process ($pid): $command (cwd: ${working_directory:-unknown})"
    fi

    log "Stopping $service_name (PID $pid)"
    kill "$pid"
    for _ in {1..20}; do
        if ! pid_is_running "$pid"; then
            rm -f "$pid_file"
            return 0
        fi
        sleep 0.5
    done
    fail "$service_name did not stop within 10 seconds (PID $pid)"
}

stop_owned_listener() {
    local port="$1"
    local service_name="$2"
    local expected_pattern="$3"
    local expected_working_directory="${4:-}"
    local pid command working_directory

    while IFS= read -r pid; do
        [[ -n "$pid" ]] || continue
        command="$(pid_command "$pid")"
        if ! pid_matches_service \
            "$pid" "$expected_pattern" "$expected_working_directory"; then
            working_directory="$(pid_working_directory "$pid")"
            fail "$service_name port $port is used by an unrelated process ($pid): $command (cwd: ${working_directory:-unknown})"
        fi
        log "Stopping untracked $service_name listener (PID $pid)"
        kill "$pid"
    done < <(lsof -tiTCP:"$port" -sTCP:LISTEN 2>/dev/null || true)
}

wait_for_port_release() {
    local port="$1"
    local service_name="$2"
    for _ in {1..20}; do
        if ! lsof -tiTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
            return 0
        fi
        sleep 0.5
    done
    fail "$service_name port $port was not released within 10 seconds"
}

# 独立后端恢复和完整停止共用身份核验，避免误停其他目录或占用同一端口的进程。
stop_server() {
    stop_pid_file "$SERVER_PID_FILE" "server" "workflow-server-1.0.0.jar" "$ROOT_DIR"
    stop_owned_listener "$SERVER_PORT" "server" "workflow-server-1.0.0.jar" "$ROOT_DIR"
    wait_for_port_release "$SERVER_PORT" "server"
}

stop_application() {
    stop_pid_file "$MOBILE_PID_FILE" "mobile" "$WEB_PROCESS_PATTERN" "$FRONTEND_DIR/workflow-mobile"
    stop_package_watchers
    stop_pid_file \
        "$WEB_PID_FILE" "web" \
        "$WEB_PROCESS_PATTERN" "$FRONTEND_DIR/workflow-web"
    stop_server
    stop_pid_file \
        "$SCHEMA_WORKER_PID_FILE" "schema worker" \
        "workflow-db-migrator-1.0.0-exec.jar" "$ROOT_DIR"
    stop_owned_listener \
        "$WEB_PORT" "web" \
        "$WEB_PROCESS_PATTERN" "$FRONTEND_DIR/workflow-web"
    stop_owned_listener "$MOBILE_PORT" "mobile" "$WEB_PROCESS_PATTERN" "$FRONTEND_DIR/workflow-mobile"
    wait_for_port_release "$MOBILE_PORT" "mobile"
    wait_for_port_release "$WEB_PORT" "web"
}

process_status() {
    local name="$1"
    local pid_file="$2"
    local pid
    if [[ ! -f "$pid_file" ]]; then
        printf '%-16s %s\n' "$name" "stopped"
        return
    fi
    pid="$(tr -d '[:space:]' <"$pid_file")"
    if [[ "$pid" =~ ^[0-9]+$ ]] && pid_is_running "$pid"; then
        printf '%-16s running (PID %s)\n' "$name" "$pid"
    else
        printf '%-16s %s\n' "$name" "stale PID file"
    fi
}

show_status() {
    process_status "server" "$SERVER_PID_FILE"
    process_status "schema-worker" "$SCHEMA_WORKER_PID_FILE"
    process_status "web" "$WEB_PID_FILE"
    process_status "mobile" "$MOBILE_PID_FILE"
    local directory package
    # 显示所有已知包，不能因当前配置禁用了业务就隐藏仍在运行的旧 watcher。
    for directory in "$FRONTEND_DIR"/packages/* "$FRONTEND_DIR"/custom/*; do
        [[ -f "$directory/package.json" || -f "$directory/watch.pid" ]] || continue
        package="${directory##*/}"
        process_status "$package" "$directory/watch.pid"
    done

    if curl --fail --silent --max-time 2 \
        "http://127.0.0.1:${SERVER_PORT}/healthz" >/dev/null 2>&1; then
        printf '%-16s %s\n' "server health" "ready"
    else
        printf '%-16s %s\n' "server health" "unavailable"
    fi
    if curl --fail --silent --max-time 2 "$WEB_URL" >/dev/null 2>&1; then
        printf '%-16s %s\n' "web health" "ready"
    else
        printf '%-16s %s\n' "web health" "unavailable"
    fi
    if curl --fail --silent --max-time 2 "$MOBILE_URL" >/dev/null 2>&1; then
        printf '%-16s %s\n' "mobile health" "ready"
    else
        printf '%-16s %s\n' "mobile health" "unavailable"
    fi
}

should_start_local_mysql() {
    case "${START_LOCAL_MYSQL:-auto}" in
        true) return 0 ;;
        false) return 1 ;;
        auto)
            [[ "$DB_HOST" == "localhost" || "$DB_HOST" == "127.0.0.1" ]]
            ;;
        *) fail "START_LOCAL_MYSQL must be auto, true, or false" ;;
    esac
}

start_mysql() {
    should_start_local_mysql || return 0
    require_command docker
    [[ -n "${DB_ROOT_PASSWORD:-}" ]] || fail "DB_ROOT_PASSWORD is required for local MySQL"
    [[ "$DB_ROOT_PASSWORD" != *"replace-with"* ]] \
        || fail "DB_ROOT_PASSWORD still contains a template placeholder"

    log "Starting local MySQL"
    (
        cd "$ROOT_DIR"
        docker compose up -d mysql --wait --wait-timeout 180
        docker compose exec -T mysql \
            bash /docker-entrypoint-initdb.d/10-database-users.sh
    )
}

build_application() {
    log "Building backend"
    (
        cd "$ROOT_DIR/workflow-server"
        mvn -B -ntp -pl workflow-app -am clean package -DskipTests
    )

    log "Installing workspace and building shared packages, PC and mobile"
    (
        cd "$FRONTEND_DIR"
        npm ci
        npm run build
    )
}

run_migrations() {
    [[ -f "$MIGRATOR_JAR" ]] || fail "Database migrator artifact was not built"
    log "Applying database migrations"
    java -jar "$MIGRATOR_JAR"
}

start_detached() {
    local pid_file="$1"
    local log_file="$2"
    local working_directory="$3"
    shift 3

    node -e '
const { closeSync, openSync, writeFileSync } = require("node:fs");
const { spawn } = require("node:child_process");
const [pidFile, logFile, cwd, command, ...args] = process.argv.slice(1);
const output = openSync(logFile, "w");
const child = spawn(command, args, {
    cwd,
    env: process.env,
    detached: true,
    stdio: ["ignore", output, output]
});
closeSync(output);
if (!child.pid) {
    throw new Error(`Unable to start ${command}`);
}
writeFileSync(pidFile, `${child.pid}\n`);
child.unref();
' "$pid_file" "$log_file" "$working_directory" "$@"
}

# 为每次启动复制独立 JAR，并通过标准输出返回路径。Spring Boot 会延迟加载嵌套依赖；
# 直接运行 target 中的文件时，再次 mvn package/clean 会破坏旧进程的类加载。
# 唯一目录避免覆盖其他仍在退出或运行中的副本，不能使用符号链接或硬链接代替复制。
prepare_runtime_jar() {
    local source_jar="$1"
    local service_name="$2"
    local run_directory runtime_jar
    [[ -s "$source_jar" ]] || fail "$service_name artifact is missing; build it before starting"
    mkdir -p "$RUNTIME_DIR"
    run_directory="$(mktemp -d "$RUNTIME_DIR/${service_name}.XXXXXX")" || return 1
    runtime_jar="$run_directory/$(basename "$source_jar")"
    if ! cp "$source_jar" "$runtime_jar"; then
        rm -rf "$run_directory"
        fail "Unable to prepare $service_name runtime artifact"
    fi
    printf '%s\n' "$runtime_jar"
}

start_schema_worker() {
    local runtime_jar
    runtime_jar="$(prepare_runtime_jar "$MIGRATOR_JAR" "schema-worker")" || return 1
    log "Starting schema worker"
    start_detached \
        "$SCHEMA_WORKER_PID_FILE" \
        "$SCHEMA_WORKER_LOG" \
        "$ROOT_DIR" \
        env \
        MIGRATION_COMMAND=schema-worker \
        SCHEMA_WORKER_ID="local-$(hostname)-$$" \
        java -jar "$runtime_jar"
}

start_server() {
    local runtime_jar
    runtime_jar="$(prepare_runtime_jar "$SERVER_JAR" "server")" || return 1
    log "Starting server"
    (
        unset SCHEMA_DATASOURCE_URL SCHEMA_DB_USERNAME SCHEMA_DB_PASSWORD
        export SPRING_FLYWAY_ENABLED=false
        export FLOWABLE_SCHEMA_UPDATE=false
        export WORKFLOW_SCHEMA_PUBLISHER_MODE=queue
        start_detached \
            "$SERVER_PID_FILE" \
            "$SERVER_LOG" \
            "$ROOT_DIR" \
            java -jar "$runtime_jar"
    )
}

start_web() {
    [[ -x "$WEB_EXECUTABLE" ]] || fail "Vite executable was not installed"
    log "Starting web development server"
    start_detached \
        "$WEB_PID_FILE" \
        "$WEB_LOG" \
        "$FRONTEND_DIR/workflow-web" \
        env \
        VITE_API_PROXY_TARGET="${VITE_API_PROXY_TARGET:-http://127.0.0.1:${SERVER_PORT}}" \
        "$WEB_EXECUTABLE" \
        --host 0.0.0.0 \
        --port "$WEB_PORT" \
        --strictPort
}

start_mobile() {
    log "Starting mobile development server"
    start_detached "$MOBILE_PID_FILE" "$MOBILE_LOG" "$FRONTEND_DIR/workflow-mobile" \
        env VITE_API_PROXY_TARGET="${VITE_API_PROXY_TARGET:-http://127.0.0.1:${SERVER_PORT}}" \
        VITE_WEB_PORT="$WEB_PORT" "$WEB_EXECUTABLE" --host 0.0.0.0 --port "$MOBILE_PORT" --strictPort
}

# 读取与 npm 构建相同的选择列表，并固定本次启动快照。
# 后端构建可能持续较久；期间编辑配置不能使 Vite 加载尚未构建的另一组业务。
load_package_services() {
    local selected package directory modules=""
    selected="$(node --input-type=module - "$FRONTEND_DIR/scripts/workspace-packages.mjs" <<'JS'
import { pathToFileURL } from 'node:url'
const { selectedWorkspacePackageDescriptors } = await import(pathToFileURL(process.argv[2]).href)
for (const { name, directory } of selectedWorkspacePackageDescriptors()) {
  console.log(`${name.replace(/^@flow\//, '')}\t${directory}`)
}
JS
    )" || fail "Unable to resolve frontend modules"
    PACKAGE_SERVICES=()
    PACKAGE_DIRECTORIES=()
    while IFS=$'\t' read -r package directory; do
        [[ -n "$package" ]] || continue
        PACKAGE_SERVICES+=("$package")
        PACKAGE_DIRECTORIES+=("$directory")
        if [[ "$package" == biz-* ]]; then
            modules="${modules:+$modules,}$package"
        fi
    done <<< "$selected"
    export FLOW_FRONTEND_MODULES="${modules:-none}"
}

# 停止按 PID 文件扫描，不依赖新配置；禁用/移除业务清单后仍能回收其旧 watcher。
# 继续使用原有 cwd 与命令身份核验，避免终止同名的其他仓库进程。
stop_package_watchers() {
    local pid_file directory package pattern
    for pid_file in "$FRONTEND_DIR"/packages/*/watch.pid "$FRONTEND_DIR"/custom/*/watch.pid; do
        [[ -f "$pid_file" ]] || continue
        directory="${pid_file%/watch.pid}"
        package="${directory##*/}"
        pattern="build-module-package.mjs --watch"
        [[ "$package" != "workflow-mobile-ui" ]] || pattern="$WEB_PROCESS_PATTERN"
        stop_pid_file "$pid_file" "$package watch" "$pattern" "$directory"
    done
}

# 直接启动构建器而非 npm 包装进程，让 PID 文件对应真实服务并可独立停止。
start_package_watchers() {
    local index package directory pid ready attempt
    ((${#PACKAGE_SERVICES[@]} > 0)) || load_package_services
    # 包路径由 workspace 目录解析器给出，业务统一位于 custom，不能按包名拼接 packages 路径。
    for index in "${!PACKAGE_SERVICES[@]}"; do
        package="${PACKAGE_SERVICES[$index]}"
        directory="${PACKAGE_DIRECTORIES[$index]}"
        if [[ "$package" == "workflow-mobile-ui" ]]; then
            start_detached "$directory/watch.pid" "$directory/watch.log" \
                "$directory" "$WEB_EXECUTABLE" build --watch
        else
            start_detached "$directory/watch.pid" "$directory/watch.log" \
                "$directory" node "$FRONTEND_DIR/scripts/build-module-package.mjs" --watch
        fi
        pid="$(cat "$directory/watch.pid")"
        ready=false
        # Vite watch 会先清理 dist；首次输出完成后再启动消费者，避免随机缺失入口。
        for attempt in {1..30}; do
            pid_is_running "$pid" || fail "$package watcher exited; see $directory/watch.log"
            # 业务包只公开 pc/mobile 子入口，不要求存在会混合两端依赖的 dist/index.js。
            # 每次启动会截断日志，因此 built 必须来自本轮完整复制/构建。
            if [[ -d "$directory/dist" ]] \
                && grep -q 'built' "$directory/watch.log" \
                && { [[ "$package" != "workflow-mobile-ui" ]] || [[ -s "$directory/dist/index.js" ]]; }; then
                ready=true
                break
            fi
            sleep 1
        done
        [[ "$ready" == true ]] || fail "$package watcher did not become ready"
    done
}

cleanup_failed_start() {
    local startup_status=$?
    trap - EXIT
    set +e
    log "Startup failed; stopping application processes started during this run." >&2
    stop_application
    exit "$startup_status"
}

wait_for_process() {
    local service_name="$1"
    local pid_file="$2"
    local url="$3"
    local log_file="$4"
    local pid
    pid="$(tr -d '[:space:]' <"$pid_file")"

    for _ in {1..90}; do
        if ! pid_is_running "$pid"; then
            tail -n 100 "$log_file" >&2 || true
            fail "$service_name exited before becoming ready"
        fi
        if curl --fail --silent --max-time 2 "$url" >/dev/null 2>&1; then
            log "$service_name is ready: $url"
            return 0
        fi
        sleep 1
    done

    tail -n 100 "$log_file" >&2 || true
    fail "$service_name did not become ready within 90 seconds"
}

start_application() {
    validate_start_environment
    validate_toolchain
    load_package_services
    stop_application
    trap cleanup_failed_start EXIT
    start_mysql
    build_application
    run_migrations
    start_schema_worker
    start_server
    wait_for_process \
        "server" "$SERVER_PID_FILE" \
        "http://127.0.0.1:${SERVER_PORT}/healthz" "$SERVER_LOG"
    start_package_watchers
    start_web
    wait_for_process "web" "$WEB_PID_FILE" "$WEB_URL" "$WEB_LOG"

    log ""
    start_mobile
    wait_for_process "mobile" "$MOBILE_PID_FILE" "$MOBILE_URL" "$MOBILE_LOG"

    log "Flow is running."
    log "Web:    $WEB_URL"
    log "Mobile: $MOBILE_URL"
    log "API:    http://127.0.0.1:${SERVER_PORT}/api"
    log "Logs:   $SERVER_LOG"
    log "        $SCHEMA_WORKER_LOG"
    log "        $WEB_LOG"
    trap - EXIT
}

# 已构建且数据库结构兼容时，只恢复后端；失败清理也只作用于本次后端，
# 避免影响仍在运行的前端、schema worker 和数据库。
cleanup_failed_backend_start() {
    local startup_status=$?
    trap - EXIT
    set +e
    log "Backend startup failed; stopping the backend started during this run." >&2
    stop_server
    exit "$startup_status"
}

restart_backend() {
    validate_start_environment
    local command
    for command in java node curl lsof ps; do
        require_command "$command"
    done
    [[ -s "$SERVER_JAR" ]] || fail "Backend artifact is missing; build it before restarting"
    stop_server
    trap cleanup_failed_backend_start EXIT
    start_server
    wait_for_process "server" "$SERVER_PID_FILE" "http://127.0.0.1:${SERVER_PORT}/healthz" "$SERVER_LOG"
    trap - EXIT
}

main() {
    load_environment

    case "$action" in
    start|restart)
        start_application
        ;;
    restart-backend)
        restart_backend
        ;;
    stop|pause)
        require_command lsof
        require_command ps
        stop_application
        log "Flow application processes are stopped."
        ;;
    status)
        require_command curl
        show_status
        ;;
    -h|--help|help)
        usage
        ;;
    *)
        usage >&2
        exit 2
        ;;
    esac
}

# 测试可加载函数并替换外部进程操作，无需读取真实 .env 或启动应用。
if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
    main
fi
