# ===================================================================
# Order Processing API - Reactive Stack
# ===================================================================

.PHONY: help build test test-unit test-integration run docker-up docker-down docker-rebuild clean

help: ## Show available commands
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | sort | \
		awk 'BEGIN {FS = ":.*?## "}; {printf "\033[36m%-20s\033[0m %s\n", $$1, $$2}'

# ---- Build ----

build: ## Compile the project (skip tests)
	mvn clean package -DskipTests

clean: ## Clean build artifacts
	mvn clean

# ---- Tests ----

test-unit: ## Run unit tests only (no Docker needed)
	mvn test

test-integration: ## Run integration tests (no Docker needed, uses H2)
	mvn verify -DskipTests=false

test: test-unit ## Alias for test-unit

# ---- Run locally ----

run: build ## Build and run locally (requires PostgreSQL on localhost:5432)
	java -jar target/order-processing-api-2.0.0.jar

# ---- Docker ----

docker-up: ## Start PostgreSQL + API with Docker Compose
	docker-compose up --build -d

docker-down: ## Stop containers (keep data)
	docker-compose down

docker-rebuild: ## Stop, remove volumes, and rebuild
	docker-compose down -v
	docker-compose up --build -d

docker-logs: ## Tail logs
	docker-compose logs -f

docker-psql: ## Open psql shell
	docker exec -it orders-postgres psql -U orders_user -d ordersdb

# ---- Quick test commands ----

curl-test: ## Send a test order
	@curl -s -w "\nHTTP Status: %{http_code}\n" -X POST http://localhost:8081/processOrder \
		-H "Content-Type: application/json" \
		-d '{"orderId":"TEST-001","customerId":"C001","orderAmount":150.00,"orderItems":[{"productId":"P1","productName":"Item A","quantity":3,"unitPrice":50.00}]}'

curl-metrics: ## Check system metrics
	@curl -s -w "\nHTTP Status: %{http_code}\n" http://localhost:8081/metrics/orders

curl-load: ## Send 100 concurrent requests
	@echo "Sending 100 concurrent requests..."
	@seq 1 100 | xargs -P 50 -I {} curl -s -o /dev/null -w "{}:%{http_code}\n" \
		-X POST http://localhost:8081/processOrder \
		-H "Content-Type: application/json" \
		-d '{"orderId":"LOAD-{}","customerId":"C001","orderAmount":100.00,"orderItems":[{"productId":"P1","productName":"Test","quantity":1,"unitPrice":100.00}]}'
	@echo "Done. Metrics:"
	@curl -s http://localhost:8081/metrics/orders

curl-health: ## Check circuit breaker health
	@curl -s -w "\nHTTP Status: %{http_code}\n" http://localhost:8081/actuator/health