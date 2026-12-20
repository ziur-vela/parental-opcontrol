using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace OpControl.Parental.Server.Data.Migrations
{
    /// <inheritdoc />
    public partial class Job30PerDeviceLock : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<bool>(
                name: "DeviceLockActive",
                table: "Devices",
                type: "boolean",
                nullable: false,
                defaultValue: false);

            migrationBuilder.AddColumn<string>(
                name: "DeviceLockKind",
                table: "Devices",
                type: "character varying(16)",
                maxLength: 16,
                nullable: true);

            migrationBuilder.AddColumn<Guid>(
                name: "DeviceLockSetByParentId",
                table: "Devices",
                type: "uuid",
                nullable: true);

            migrationBuilder.AddColumn<DateTime>(
                name: "DeviceLockSetUtc",
                table: "Devices",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.AddColumn<DateTime>(
                name: "DeviceLockUntilUtc",
                table: "Devices",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.CreateIndex(
                name: "IX_Devices_DeviceLockActive_DeviceLockUntilUtc",
                table: "Devices",
                columns: new[] { "DeviceLockActive", "DeviceLockUntilUtc" });
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropIndex(
                name: "IX_Devices_DeviceLockActive_DeviceLockUntilUtc",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "DeviceLockActive",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "DeviceLockKind",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "DeviceLockSetByParentId",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "DeviceLockSetUtc",
                table: "Devices");

            migrationBuilder.DropColumn(
                name: "DeviceLockUntilUtc",
                table: "Devices");
        }
    }
}
