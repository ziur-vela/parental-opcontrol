using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace OpControl.Parental.Server.Data.Migrations
{
    /// <inheritdoc />
    public partial class Job48DeviceMetricsTemperature : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<int>(
                name: "MetricsGpuPercent",
                table: "Devices",
                type: "integer",
                nullable: true);

            migrationBuilder.AddColumn<double>(
                name: "MetricsTemperatureCelsius",
                table: "Devices",
                type: "double precision",
                nullable: true);

            migrationBuilder.AddColumn<string>(
                name: "MetricsTemperatureSource",
                table: "Devices",
                type: "character varying(16)",
                maxLength: 16,
                nullable: true);

            migrationBuilder.AddColumn<int>(
                name: "MetricsThermalStatus",
                table: "Devices",
                type: "integer",
                nullable: true);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "MetricsGpuPercent",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "MetricsTemperatureCelsius",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "MetricsTemperatureSource",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "MetricsThermalStatus",
                table: "Devices");
        }
    }
}
